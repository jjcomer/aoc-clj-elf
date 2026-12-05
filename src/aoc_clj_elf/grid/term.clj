(ns aoc-clj-elf.grid.term
  "Terminal primitives for stepping grid display: escape sequences, a
  redirectable writer, and the real /dev/tty terminal."
  (:require [clojure.string :as str]))

(def enter-alt "\u001b[?1049h\u001b[?25l")
(def leave-alt "\u001b[?25h\u001b[?1049l")
(def sync-start "\u001b[?2026h")
(def sync-end "\u001b[?2026l")
(def home "\u001b[H")
(def clear-below "\u001b[J")

(defn switch-writer
  "A Writer that writes to `real` when @target is nil, else to the
  StringWriter in @target. flush flushes `real`."
  [real target]
  (let [dest (fn ^java.io.Writer [] (or @target real))]
    (proxy [java.io.Writer] []
      (write
        ([x]
         (let [w (dest)]
           (cond
             (integer? x) (.write w (int x))
             (string? x) (.write w ^String x)
             :else (.write w ^chars x))))
        ([x off len]
         (let [w (dest)]
           (if (string? x)
             (.write w ^String x (int off) (int len))
             (.write w ^chars x (int off) (int len))))))
      (flush [] (.flush ^java.io.Writer real))
      (close [] nil))))

(defn- terminal-console?
  "True when System/console is a terminal. isTerminal exists on JDK 22+;
  on older JDKs a non-nil console is taken to be a terminal."
  []
  (if-let [c (System/console)]
    (try
      (boolean (.isTerminal ^java.io.Console c))
      (catch Throwable _ true))
    false))

(defn available?
  "True when stdin/stdout are a terminal and /dev/tty can be opened."
  []
  (try
    (boolean
     (and (terminal-console?)
          (with-open [_ (java.io.FileInputStream. "/dev/tty")] true)))
    (catch Throwable _ false)))

(defn- stty
  "Run stty against /dev/tty, returning trimmed stdout."
  [& args]
  (let [pb (ProcessBuilder. ^java.util.List (into ["stty"] args))
        _ (.redirectInput pb (java.lang.ProcessBuilder$Redirect/from (java.io.File. "/dev/tty")))
        p (.start pb)
        out (slurp (.getInputStream p))]
    (.waitFor p)
    (str/trim out)))

(defn open
  "The real terminal on /dev/tty, as a map of functions."
  []
  (let [in (java.io.FileInputStream. "/dev/tty")
        out (java.io.FileOutputStream. "/dev/tty")
        saved (atom nil)
        hook? (atom false)
        write (fn [s]
                (.write out (.getBytes ^String s "UTF-8"))
                (.flush out))
        leave! (fn []
                 (when-let [s @saved]
                   (reset! saved nil)
                   (write leave-alt)
                   (stty s)))
        enter! (fn []
                 (when-not @saved
                   (reset! saved (stty "-g"))
                   (stty "-icanon" "-echo" "min" "1")
                   (write enter-alt)
                   (when (compare-and-set! hook? false true)
                     (.addShutdownHook (Runtime/getRuntime)
                                       (Thread. ^Runnable leave!)))))]
    {:write write
     :read-key (fn [] (let [b (.read in)] (if (neg? b) \q (char b))))
     :key-ready? (fn [] (pos? (.available in)))
     :size (fn []
             (let [[rows cols] (map parse-long (str/split (stty "size") #"\s+"))]
               [cols rows]))
     :enter! enter!
     :leave! leave!}))
