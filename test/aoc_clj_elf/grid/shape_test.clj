(ns aoc-clj-elf.grid.shape-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [aoc-clj-elf.grid.shape :as shape]))

(deftest vector-of-vectors
  (let [{:keys [bounds cell]} (shape/accessors [[1 2 3] [4 5 6]] {})]
    (is (= [0 0 2 1] bounds))
    (is (= 6 (cell [2 1])))
    (is (= 4 (cell [0 1])))
    (is (nil? (cell [3 0])))))

(deftest strings
  (doseq [g [["abc" "def"] '("abc" "def")]]
    (let [{:keys [bounds cell]} (shape/accessors g {})]
      (is (= [0 0 2 1] bounds))
      (is (= \f (cell [2 1])))
      (is (= \b (cell [1 0])))
      (is (nil? (cell [5 0])))
      (is (nil? (cell [0 5]))))))

(deftest point-map
  (let [{:keys [bounds cell]} (shape/accessors {[1 2] :a [4 0] :b} {})]
    (is (= [1 0 4 2] bounds))
    (is (= :a (cell [1 2])))
    (is (nil? (cell [0 0])))))

(deftest point-set
  (let [{:keys [bounds cell]} (shape/accessors #{[1 2] [4 0]} {})]
    (is (= [1 0 4 2] bounds))
    (is (true? (cell [4 0])))
    (is (nil? (cell [0 0])))))

(deftest ragged-rows
  (let [{:keys [bounds cell]} (shape/accessors ["ab" "abcd"] {})]
    (is (= [0 0 3 1] bounds))
    (is (nil? (cell [3 0])))
    (is (= \d (cell [3 1]))))
  (is (= [0 0 2 1] (:bounds (shape/accessors [[1] [1 2 3]] {})))))

(deftest empty-grids
  (doseq [g [[] {} #{}]]
    (is (nil? (:bounds (shape/accessors g {}))) (pr-str g))))

(deftest custom-fns
  (let [{:keys [bounds cell]} (shape/accessors :anything
                                               {:bounds (fn [_] [0 0 1 1])
                                                :cell (fn [_ p] p)})]
    (is (= [0 0 1 1] bounds))
    (is (= [1 0] (cell [1 0])))))

(deftest row-col
  (let [seen (atom nil)
        {:keys [bounds cell]} (shape/accessors :anything
                                               {:coords :row-col
                                                :bounds (fn [_] [0 0 2 5])
                                                :cell (fn [_ p] (reset! seen p) :v)})]
    (is (= [0 0 5 2] bounds))
    (is (= :v (cell [4 1])))
    (is (= [1 4] @seen))))

(deftest unknown-shape
  (let [e (try (shape/accessors "abc" {})
               (catch clojure.lang.ExceptionInfo e e))]
    (is (instance? clojure.lang.ExceptionInfo e))
    (is (= :aoc-clj-elf.grid/unknown-shape (:type (ex-data e))))
    (is (= "grid/show doesn't know how to read a java.lang.String. Pass :bounds and :cell in the options."
           (ex-message e)))))

(deftest flip
  (is (= [2 1] (shape/flip [1 2]))))

(deftest row-col-point-map-and-set
  ;; [row col] keys: one row, three columns
  (let [{:keys [bounds cell]} (shape/accessors {[0 0] \b [0 1] \a [0 2] \c}
                                               {:coords :row-col})]
    (is (= [0 0 2 0] bounds))
    (is (= \a (cell [1 0]))))
  (let [{:keys [bounds cell]} (shape/accessors #{[0 0] [0 2]} {:coords :row-col})]
    (is (= [0 0 2 0] bounds))
    (is (true? (cell [2 0])))
    (is (nil? (cell [0 2])))))

(deftest lazy-seq-of-vectors
  (let [{:keys [bounds cell]} (shape/accessors (map vec ["#." ".#"]) {})]
    (is (= [0 0 1 1] bounds))
    (is (= \# (cell [1 1])))
    (is (= \. (cell [1 0])))))

(deftest non-point-keys-are-unknown-shape
  (doseq [g [#{[[1 2] :up]} {[[1 2] :up] 1} #{:a} {"k" 1}]]
    (let [e (try (shape/accessors g {}) nil
                 (catch Exception e e))]
      (is (= :aoc-clj-elf.grid/unknown-shape (:type (ex-data e))) (pr-str g))
      (is (str/includes? (str (ex-message e)) "[x y]") (pr-str g)))))

(deftest nil-grid-message
  (let [e (try (shape/accessors nil {}) nil (catch Exception e e))]
    (is (= "grid/show doesn't know how to read nil. Pass :bounds and :cell in the options."
           (ex-message e)))))
