(ns aoc-clj-elf.core
  (:require [aoc-clj-elf.runner :as runner]
            [aoc-clj-elf.generate :as generate]
            [aoc-clj-elf.api :as api]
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
    (f (cli/parse-opts args spec))))

(defn- run-for-puzzle
  "Like `run-with-opts` for tasks that act on a puzzle: fills in the default
  year/day and validates them before calling (f year day)"
  [args f]
  (run-with-opts util/general-input-spec args
                 (fn [opts]
                   (let [{:keys [error opts]} (util/resolve-year-day opts (util/now))]
                     (if error
                       (do (println (format "%s\n\n%s" error (util/show-help util/general-input-spec)))
                           (System/exit 1))
                       (f (:year opts) (:day opts)))))))

(defn solve-task [input-dir auth-file args]
  (run-for-puzzle args #(runner/run-solution auth-file input-dir %1 %2)))

(defn run-tests-task [args]
  (run-for-puzzle args runner/run-tests))

(defn gen-new-task [args]
  (run-for-puzzle args generate/generate-solution))

(defn get-input-task [auth-file input-dir args]
  (run-for-puzzle args #(when-not (api/download-input auth-file input-dir %1 %2)
                          (System/exit 1))))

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
