(ns aoc-clj-elf.core
  (:require [aoc-clj-elf.runner :as runner]
            [aoc-clj-elf.generate :as generate]
            [aoc-clj-elf.api :as api]
            [aoc-clj-elf.init :as init]
            [aoc-clj-elf.util :as util]
            [clojure.string :as str]
            [babashka.cli :as cli]))

(def ^:private help-flags #{"--help" ":help" "-h" ":h"})

(defn- run-with-opts
  "Prints help if requested, otherwise parses args with spec and calls f with
  the opts. Help is checked before parsing so it works even when required
  options are missing."
  [spec args f]
  (if (some help-flags args)
    (println (util/show-help spec))
    (f (cli/parse-opts (util/normalize-args args) spec))))

(defn- run-for-puzzle
  "Like `run-with-opts` for tasks that act on a puzzle: fills in the default
  year/day and validates them before calling f with the opts map"
  [spec args f]
  (run-with-opts spec args
                 (fn [opts]
                   (let [{:keys [error opts]} (util/resolve-year-day opts (util/now))]
                     (if error
                       (do (println (format "%s\n\n%s" error (util/show-help spec)))
                           (System/exit 1))
                       (f opts))))))

(defn- debug-opts [opts]
  (select-keys opts [:debug :pretty]))

(defn solve-task [input-dir auth-file args]
  (run-for-puzzle util/debug-input-spec args
                  (fn [{:keys [year day] :as opts}]
                    (runner/run-solution auth-file input-dir year day (debug-opts opts)))))

(defn run-tests-task [args]
  (run-for-puzzle util/debug-input-spec args
                  (fn [{:keys [year day] :as opts}]
                    (runner/run-tests year day (debug-opts opts)))))

(defn gen-new-task [args]
  (run-for-puzzle util/general-input-spec args
                  (fn [{:keys [year day]}] (generate/generate-solution year day))))

(defn get-input-task [auth-file input-dir args]
  (run-for-puzzle util/general-input-spec args
                  (fn [{:keys [year day]}]
                    (when-not (api/download-input auth-file input-dir year day)
                      (System/exit 1)))))

(def store-auth-spec
  (util/gen-spec {:session {:alias :s
                            :validate #(not (str/blank? %))
                            :desc "Session key from browser cookie"
                            :require true}
                  :year {:desc "The year this session key is associated with. Defaults to the current year"
                         :coerce :long
                         :alias :y}
                  :help {:alias :h
                         :coerce :boolean
                         :desc "Print out task help"}}
                 {:year (util/get-current-year)}))

(defn store-auth-task [auth-file args]
  (run-with-opts store-auth-spec args
                 (fn [{:keys [year session]}] (api/store-auth auth-file year session))))

(defn init-task [args]
  (if (some help-flags args)
    (println "Sets up bb.edn, .gitignore and src/ in the current directory. Existing files are left alone.")
    (do (run! println (init/init! "."))
        (println (str "\nNext: store your session with `" util/*cmd* " auth :session <SESSION>`, "
                      "then run `" util/*cmd* " new` to start today's puzzle")))))

;; Single entry point

(def default-input-dir "input")
(def default-auth-file "auth.edn")

(def commands
  [["new" "Creates a skeleton solution for a puzzle" gen-new-task]
   ["get" "Downloads the input for a puzzle" #(get-input-task default-auth-file default-input-dir %)]
   ["solve" "Runs a solution against its input, downloading the input if needed" #(solve-task default-input-dir default-auth-file %)]
   ["test" "Runs the tests in a solution" run-tests-task]
   ["auth" "Stores your AoC session token" #(store-auth-task default-auth-file %)]
   ["init" "Sets up a new AoC project in the current directory" init-task]])

(defn- print-usage []
  (println (str "Usage: " util/*cmd* " <command> [options]\n\nCommands:"))
  (doseq [[cmd desc] commands]
    (println (format "  %-6s %s" cmd desc)))
  (println (str "\nPuzzle commands take :year <YEAR> and :day <DAY>, defaulting to today's puzzle during the event."
                "\nRun `" util/*cmd* " <command> :help` for a command's options.")))

(defn -main
  "Runs a command, e.g. `bb aoc solve :day 4`. Set up a bb task with
  `(apply aoc-clj-elf.core/-main *command-line-args*)`, or run directly with
  `bb -m aoc-clj-elf.core <command>`."
  [& args]
  (binding [util/*cmd* "bb aoc"]
    (let [[cmd & cmd-args] args
          command (some #(when (= cmd (first %)) %) commands)]
      (cond
        command ((nth command 2) cmd-args)
        (or (nil? cmd) (contains? (conj help-flags "help") cmd)) (print-usage)
        :else (do (println (str "Unknown command: " cmd "\n"))
                  (print-usage)
                  (System/exit 1))))))
