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
    (is (str/includes? m ":pixels"))))

(deftest state-shaped-points
  (let [m (message {:layers [{:points #{[[1 2] :up]}}]})]
    (is (str/includes? m "[[1 2] :up]"))
    (is (str/includes? m "[x y]"))))

(deftest problems-in-ex-data
  (let [e (try (spec/check-opts! {:mode :nope}) (catch Exception e e))]
    (is (= :aoc-clj-elf.grid/invalid-opts (:type (ex-data e))))
    (is (seq (:problems (ex-data e))))))

(deftest constant-form
  (is (true? (spec/constant-form? '{:mode :pixels :layers [{:points #{[1 2]} :color [1 2 3]}]})))
  (is (false? (spec/constant-form? '{:char my-fn})))
  (is (false? (spec/constant-form? '{:info (inc i)}))))
