(ns aoc-clj-elf.runner
  (:require [clojure.test :as test]
            [babashka.fs :as fs]
            [clojure.java.io :as io]
            [bling.core :as bling]
            [aoc-clj-elf.debug :as debug]
            [aoc-clj-elf.util :as util]
            [aoc-clj-elf.api :as api]))

(defn get-input
  [auth-file input-dir year day]
  (let [input-path (fs/path input-dir (str year) (str day ".txt"))]
    (when-not (fs/exists? input-path)
      (api/download-input auth-file input-dir year day))
    (when (fs/exists? input-path)
      (slurp (str input-path)))))

(defn- load-solution-ns
  "Requires the solution ns for year/day, returning its symbol, or nil (after
  printing a hint) if there is no solution file yet. Debug settings are applied
  first, because `dbg` decides what to expand to as the solution loads."
  [year day debug-opts]
  (let [solution-ns (util/gen-solution-ns year day)]
    (if (some #(io/resource (str "y" year "/d" day %)) [".clj" ".cljc" ".bb"])
      (do (debug/configure! debug-opts)
          (require solution-ns)
          solution-ns)
      (println (format "No solution found for year %s day %s. Create one with `%s new :year %s :day %s`"
                       year day util/*cmd* year day)))))

(defn- resolve-solution-fn
  [solution-ns fn-name]
  (or (ns-resolve solution-ns fn-name)
      (throw (ex-info (format "Solution namespace %s is missing the `%s` fn" solution-ns fn-name)
                      {:ns solution-ns :fn fn-name}))))

(defn- show-result
  [label {:keys [return time]}]
  (bling/callout {:type :positive
                  :label label}
                 (format "Result: %s\n%s" (pr-str return) time)))

(defn run-solution
  ([auth-file input-dir year day]
   (run-solution auth-file input-dir year day {}))
  ([auth-file input-dir year day debug-opts]
   (when-let [solution-ns (load-solution-ns year day debug-opts)]
    (if-let [input (get-input auth-file input-dir year day)]
      (let [generator-fn (resolve-solution-fn solution-ns 'generator)
            part1-fn (resolve-solution-fn solution-ns 'solve-part-1)
            part2-fn (resolve-solution-fn solution-ns 'solve-part-2)
            generator (util/time-execution (generator-fn input))
            parsed-input (:return generator)]
        (bling/callout {:type :info
                        :label "Input Generation"}
                       (:time generator))
        (show-result "Part 1 Solution" (util/time-execution (part1-fn parsed-input)))
        (show-result "Part 2 Solution" (util/time-execution (part2-fn parsed-input))))
      (System/exit 1)))))

(defn run-tests
  ([year day]
   (run-tests year day {}))
  ([year day debug-opts]
   (if-let [test-ns (load-solution-ns year day debug-opts)]
     (let [{:keys [fail error]} (test/run-tests test-ns)]
       ;; Exit non-zero so scripts and CI notice failures
       (when (pos? (+ fail error))
         (System/exit 1)))
     (System/exit 1))))
