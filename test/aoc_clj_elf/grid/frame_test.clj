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
  (is (= [128 0 0] (frame/rgb [127.6 0 0])))
  (is (= [255 0 1] (frame/rgb [255.4 0 1/2])))
  (is (thrown? clojure.lang.ExceptionInfo (frame/rgb [256.4 0 0])))
  (is (thrown? clojure.lang.ExceptionInfo (frame/rgb [-0.6 0 0])))
  (is (thrown? clojure.lang.ExceptionInfo (frame/rgb [1 2 "3"])))
  (is (vector? (frame/rgb :red)))
  (is (not= (frame/rgb :grey) (frame/rgb :black))))

(deftest clip
  (let [g (vec (repeat 5 "abcde"))
        r (frame/text (frame/prepare g {}) {} {:max-width 3 :max-height 2 :ansi? false})]
    (is (= "abc\nabc" (:text r)))
    (is (true? (:clipped? r)))
    (is (false? (:clipped? (frame/text (frame/prepare g {}) {}
                                       {:max-width 5 :max-height 5 :ansi? false}))))))

(deftest clip-with-border
  (let [g (vec (repeat 5 "abcde"))
        opts {:border true}
        r (frame/text (frame/prepare g opts) opts {:max-width 4 :max-height 3 :ansi? false})]
    (is (= "┌───\n│abc\n│abc" (:text r)))
    (is (= [4 4 4] (map count (str/split-lines (:text r)))))
    (is (true? (:clipped? r)))
    (is (false? (:clipped? (frame/text (frame/prepare g opts) opts
                                       {:max-width 7 :max-height 7 :ansi? false}))))))

(deftest size-counts-border
  (let [p (frame/prepare ["ab" "cd"] {})]
    (is (= [2 2] (frame/size p {})))
    (is (= [4 4] (frame/size p {:border true})))
    (is (nil? (frame/size (frame/prepare #{} {}) {:border true})))))

(deftest ansi-outside-and-reset
  (let [r (frame/text (frame/prepare ["."] {:layers [{:points #{[1 0]} :char \G :color :red}]})
                      {} {:max-width 10 :max-height 10 :ansi? true})]
    (is (str/includes? (:text r) "\u001b[48;2;40;40;40m"))
    (is (str/includes? (:text r) "\u001b[38;2;"))
    (is (str/ends-with? (:text r) "\u001b[0m"))))

(deftest empty-grid-far-points-capped
  (let [t (System/nanoTime)
        p (frame/prepare [] {:layers [{:points #{[0 0] [100000 100000]}}]})]
    (is (= [0 0 0 0] (:bounds p)))
    (is (= 1 (:dropped p)))
    (is (< (/ (- (System/nanoTime) t) 1e9) 2))))

(deftest empty-grid-span-kept
  (let [p (frame/prepare #{} {:layers [{:points #{[0 0] [500 300]}}]})]
    (is (= [0 0 500 300] (:bounds p)))
    (is (= 0 (:dropped p)))))

(deftest row-col-point-map-keys-flip
  (let [p (frame/prepare [".."  ".."] {:coords :row-col :layers [{:points {[1 0] 5}}]})]
    (is (= \5 (get-in p [:overlay [0 1] :char])))))

(deftest collection-layer-default-char
  (is (= \* (get-in (frame/prepare ["."] {:layers [{:points #{[0 0]}}]})
                    [:overlay [0 0] :char]))))

(deftest gray-is-grey
  (is (= (frame/rgb :grey) (frame/rgb :gray))))

(deftest bad-colour-throws
  (doseq [c ["red" :purple [1 2] [300 0 0] 5]]
    (let [e (try (frame/rgb c) nil (catch Exception e e))]
      (is (some? e) (pr-str c))
      (is (str/includes? (str (ex-message e)) (pr-str c)) (pr-str c))
      (is (str/includes? (str (ex-message e)) ":orange") (pr-str c)))))

(deftest char-fns-coerced
  (let [line (fn [g opts] (:text (frame/text (frame/prepare g opts) opts
                                             {:max-width 99 :max-height 99 :ansi? false})))]
    (is (= "#" (line ["a"] {:char (constantly true)})))
    (is (= "1" (line ["a"] {:char (constantly 12)})))
    (is (= "a" (line ["x"] {:char (constantly "abc")})))
    (is (= "4" (line ["."] {:layers [{:points #{[0 0]} :char (fn [_] 42)}]})))
    (is (= "u" (line ["."] {:layers [{:points #{[0 0]} :char (fn [_] "up")}]})))))
