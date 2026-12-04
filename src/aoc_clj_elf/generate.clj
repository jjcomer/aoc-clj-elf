(ns aoc-clj-elf.generate
  (:require [babashka.fs :as fs]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [bling.core :as bling]))

(def custom-template-file
  "Put a file with this name in the project root to override the bundled template"
  "solution.template")

(defn- solution-template
  []
  (if (fs/exists? custom-template-file)
    (slurp custom-template-file)
    (slurp (io/resource "solution.template"))))

(defn generate-solution
  [year day]
  (let [solution-path (fs/path "src" (str "y" year))
        full-path (fs/path solution-path (str "d" day ".clj"))]
    (if (fs/exists? full-path)
      (bling/callout {:type :warning}
                     (format "Solution for year %s and day %s already exists" year day))
      (do
        (fs/create-dirs solution-path)
        (spit (str full-path)
              (-> (solution-template)
                  (str/replace "__YEAR__" (str year))
                  (str/replace "__DAY__" (str day))))
        (bling/callout {:type :positive}
                       (format "Created template for year %s and day %s at %s" year day (str full-path)))))))
