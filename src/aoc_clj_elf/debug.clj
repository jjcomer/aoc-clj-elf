(ns aoc-clj-elf.debug
  "Debug helpers for solutions. `(dbg form)` prints a labelled value and returns
  it. Debugging is decided when a solution file is loaded: `bb aoc solve --debug`
  turns it on, and without `--debug` every `dbg` call expands to the bare form, so
  it costs nothing at run time. In a REPL it defaults to on."
  (:require [babashka.fs :as fs]
            [bling.core :as bling]
            [clojure.java.io :as io]
            [clojure.pprint :as pp]))

(defonce settings
  (atom {:enabled? true
         :pretty? true
         :print-length 100
         :print-level 10}))

(defn configure!
  "Sets debugging from CLI options. Takes effect for code loaded afterwards."
  [{:keys [debug pretty]}]
  (swap! settings assoc
         :enabled? (boolean debug)
         :pretty? (not (false? pretty))))

(def ^:private max-string-length
  "Strings longer than this are cut short, so `(dbg input)` doesn't print the whole input"
  1000)

(def ^:private too-deep
  "Stands in for collections nested deeper than :print-level, as `prn` does"
  (symbol "#"))

(defn- shorten
  "A copy of `value` cut down to the print limits, for printing only.
  `pprint` ignores `*print-level*` (and recurses forever on values that nest
  forever), so depth is cut here. Each collection keeps one item more than
  `print-length` so the printer still shows `...` where items were dropped."
  [value print-length print-level]
  (letfn [(cut [v depth]
            (cond
              (and (string? v) (> (count v) max-string-length))
              (str (subs v 0 max-string-length) "... (" (count v) " chars)")

              (not (coll? v)) v
              (>= depth print-level) too-deep

              :else
              (let [items (map #(cut % (inc depth)) (take (inc print-length) v))]
                (cond
                  (map-entry? v) (vec items)
                  (record? v) (into {} items)
                  ;; `empty` keeps sorted/ordered map and set types (and so their order)
                  (or (map? v) (set? v)) (into (empty v) items)
                  (vector? v) (vec items)
                  :else items))))]
    (cut value 0)))

(defn print-debug
  "Prints `label` (dimmed) and `value` using the current settings"
  [label value]
  (let [{:keys [pretty? print-length print-level]} @settings
        value (shorten value print-length print-level)]
    (binding [*print-length* print-length
              *print-level* print-level]
      (if pretty?
        (do (println (bling/bling [:subtle label]))
            (pp/pprint value))
        (println (str (bling/bling [:subtle label]) " " (pr-str value)))))))

(defn- on-disk
  "The absolute path of `file`. babashka sets `*file*` to an absolute path, but
  JVM Clojure sets it relative to the classpath (e.g. `y2026/d4.clj` for
  `src/y2026/d4.clj`), so look those up on the classpath. Nil if not found."
  [file]
  (if (fs/absolute? file)
    file
    (when-let [url (io/resource file)]
      (when (= "file" (.getProtocol url))
        (fs/path (.toURI url))))))

(defn- source-file
  "`file` relative to the working directory when it is inside it"
  [file]
  (when file
    (if-let [abs (some-> (on-disk file) fs/absolutize)]
      (let [cwd (fs/cwd)]
        (str (if (fs/starts-with? abs cwd) (fs/relativize cwd abs) abs)))
      file)))

(defmacro dbg
  "Prints `form` and its value, then returns the value. When debugging is off as
  the code is loaded, expands to just `form`."
  [form]
  (if-not (:enabled? @settings)
    form
    (let [line (or (:line (meta &form)) (:line (meta form)))
          file (source-file *file*)
          label (str "[" file (when line (str ":" line)) "] " (pr-str form) " =>")]
      `(let [v# ~form]
         (print-debug ~label v#)
         v#))))
