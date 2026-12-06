(ns aoc-clj-elf.grid.spec-test
  (:require [aoc-clj-elf.grid.spec :as spec]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]))

(defn- message [opts]
  (try (spec/check-opts! opts) nil
       (catch Exception e (ex-message e))))

(deftest valid-opts-pass
  (let [opts {:bounds (fn [_] [0 0 1 1])
              :cell (fn [_ _] nil)
              :char (fn [_] \.)
              :color (fn [_] :red)
              :coords :row-col
              :mode :chars
              :info {:step 1}
              :delay-ms 10
              :layers [{:points #{[1 2]} :char \X :color :grey}
                       {:points {[1 2] :a} :char str :color [1 2 255] :label "guard"}
                       {:points [[0 0]] :char "ab" :color (fn [_] :red)}]}]
    (is (= opts (spec/check-opts! opts)))
    (is (= {} (spec/check-opts! {})))))

(deftest bad-color-message
  (let [m (message {:layers [{:points #{} :color "red"}]})]
    (is (str/starts-with? m "Invalid grid options:"))
    (is (str/includes? m ":layers 0 :color"))
    (is (str/includes? m "\"red\""))
    (is (str/includes? m ":red"))))

(deftest unknown-key
  (let [m (message {:colour :red})]
    (is (str/includes? m ":colour"))
    (is (str/includes? m "unknown key")))
  (is (str/includes? (message {:layers [{:points #{} :colr :red}]}) ":layers 0 :colr")))

(deftest bad-mode
  (let [m (message {:mode :pixel})]
    (is (str/includes? m ":chars"))
    (is (str/includes? m ":pixels"))
    (is (str/includes? m ":mode: got :pixel"))))

(deftest state-shaped-points
  (let [m (message {:layers [{:points #{[[1 2] :up]}}]})]
    (is (str/includes? m "got [[1 2] :up]"))
    (is (str/includes? m "[x y]")))
  (let [m (message {:layers [{:points #{[1 2] [[1 2] :up]}}]})
        lines (rest (str/split-lines m))]
    (is (= 1 (count lines)))
    (is (str/includes? m "got [[1 2] :up]"))
    (is (not-any? #(str/includes? % "got [1 2]") lines))))

(deftest strict-rejections
  (doseq [[opts needle] [[{:char \X} ":char"]
                         [{:color :red} ":color"]
                         [{:layers [{:points {[1 2] :a [1 :x] :b}}]} "[1 :x]"]
                         [{:layers [{:points #{} :char 5}]} ":layers 0 :char"]
                         [{:layers {:points #{}}} ":layers"]
                         [{:layers [5]} "expected a layer map"]
                         [{:delay-ms -1} ":delay-ms"]
                         [{:layers [{:points #{} :color [300 0 0]}]} "[300 0 0]"]
                         [{:coords :yx} ":coords"]
                         [[1 2] "map"]]]
    (let [m (message opts)]
      (is (some? m) (pr-str opts))
      (when m (is (str/includes? m needle) (pr-str opts))))))

(deftest concise-messages
  (is (< (count (message {:layers [{:points (range 100000)}]})) 1000))
  (is (= 1 (count (rest (str/split-lines (message {:layers [5]}))))))
  (is (= 1 (count (rest (str/split-lines
                         (message {:layers [{:points #{} :color [1 2 "x"]}]}))))))
  (is (= 1 (count (rest (str/split-lines
                         (message {:layers [{:points {[1 2] :a [1 :x] :b}}]}))))))
  (let [m (message {:layers [{:points (range 10)}]})]
    (is (= 4 (count (rest (str/split-lines m)))))
    (is (str/includes? m "and 7 more"))))

(deftest problems-in-ex-data
  (let [e (try (spec/check-opts! {:mode :nope}) (catch Exception e e))]
    (is (= :aoc-clj-elf.grid/invalid-opts (:type (ex-data e))))
    (is (seq (:problems (ex-data e))))))

(deftest constant-form
  (is (true? (spec/constant-form? '{:mode :pixels :layers [{:points #{[1 2]} :color [1 2 3]}]})))
  (is (false? (spec/constant-form? '{:char my-fn})))
  (is (false? (spec/constant-form? '{:info (inc i)}))))

(deftest border-option
  (is (some? (spec/check-opts! {:border true})))
  (is (some? (spec/check-opts! {:border false})))
  (is (str/includes? (message {:border "yes"}) ":border: got \"yes\"")))

(deftest fractional-colours
  (is (some? (spec/check-opts! {:layers [{:points #{} :color [127.6 0 0]}]})))
  (is (str/includes? (message {:layers [{:points #{} :color [256.4 0 0]}]}) "[256.4 0 0]")))

(deftest gray-accepted
  (is (some? (spec/check-opts! {:layers [{:points #{} :color :gray}]}))))

(deftest nil-points-allowed
  (is (some? (spec/check-opts! {:layers [{:points nil :char \X}]}))))

(deftest layers-any-sequence-nil-entries-skipped
  (doseq [layers [(list {:points #{}})
                  (for [i (range 2)] {:points #{[i 0]}})
                  [nil {:points #{}}]
                  [(when false {:points #{}})]]]
    (is (some? (spec/check-opts! {:layers layers})) (pr-str layers)))
  (is (str/includes? (message {:layers [nil {:points #{} :colr 1}]}) ":layers 1 :colr"))
  (is (str/includes? (message {:layers (list {:points #{} :color "red"})}) ":layers 0 :color"))
  (is (str/includes? (message {:layers {:points #{}}}) "sequence")))
