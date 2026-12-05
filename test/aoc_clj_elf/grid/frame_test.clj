(ns aoc-clj-elf.grid.frame-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [aoc-clj-elf.grid.frame :as frame]))

(deftest far-point-capped
  (let [t (System/nanoTime)
        p (frame/prepare ["."] {:layers [{:points #{[100000 0]} :char \X}]})]
    (is (= [0 0 0 0] (:bounds p)))
    (is (= 1 (:dropped p)))
    (is (< (/ (- (System/nanoTime) t) 1e9) 2))))

(deftest margin-kept
  (let [p (frame/prepare ["."] {:layers [{:points #{[3 -2]}}]})]
    (is (= [0 -2 3 0] (:bounds p)))
    (is (= [0 0 0 0] (:grid-bounds p)))
    (is (= 0 (:dropped p)))))

(deftest default-chars
  (is (= [\a \space \# \. \7 \x \space]
         (map frame/default-char [\a nil true false 7 "xy" ""]))))

(deftest rgb
  (is (= [1 2 3] (frame/rgb [1 2 3])))
  (is (vector? (frame/rgb :red)))
  (is (not= (frame/rgb :grey) (frame/rgb :black))))

(deftest clip
  (let [g (vec (repeat 5 "abcde"))
        r (frame/text (frame/prepare g {}) {} {:max-width 3 :max-height 2 :ansi? false})]
    (is (= "abc\nabc" (:text r)))
    (is (true? (:clipped? r)))
    (is (false? (:clipped? (frame/text (frame/prepare g {}) {}
                                       {:max-width 5 :max-height 5 :ansi? false}))))))

(deftest ansi-outside-and-reset
  (let [r (frame/text (frame/prepare ["."] {:layers [{:points #{[1 0]} :char \G :color :red}]})
                      {} {:max-width 10 :max-height 10 :ansi? true})]
    (is (str/includes? (:text r) "\u001b[48;2;40;40;40m"))
    (is (str/includes? (:text r) "\u001b[38;2;"))
    (is (str/ends-with? (:text r) "\u001b[0m"))))
