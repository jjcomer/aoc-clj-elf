(ns aoc-clj-elf.debug
  "Debug helpers for solutions. `(dbg form)` prints a labelled value and returns
  it. Debugging is decided when a solution file is loaded: `bb aoc solve --debug`
  turns it on, and without `--debug` every `dbg` call expands to the bare form, so
  it costs nothing at run time. In a REPL it defaults to on."
  (:require [babashka.fs :as fs]
            [bling.core :as bling]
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

(defn print-debug
  "Prints `label` (dimmed) and `value` using the current settings"
  [label value]
  (let [{:keys [pretty? print-length print-level]} @settings]
    (binding [*print-length* print-length
              *print-level* print-level]
      (if pretty?
        (do (println (bling/bling [:subtle label]))
            (pp/pprint value))
        (println (str (bling/bling [:subtle label]) " " (pr-str value)))))))

(defn- source-file
  "`file` relative to the working directory when it is inside it"
  [file]
  (when file
    (let [abs (fs/absolutize file)
          cwd (fs/cwd)]
      (str (if (fs/starts-with? abs cwd) (fs/relativize cwd abs) file)))))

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
