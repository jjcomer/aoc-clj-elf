(ns aoc-clj-elf.debug-test
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [clojure.string :as str]
            [aoc-clj-elf.debug :as debug :refer [dbg]]))

(use-fixtures :each
  (fn [t]
    (let [saved @debug/settings]
      (try (t)
           (finally (reset! debug/settings saved))))))

(defn- strip
  "Removes ANSI colour codes"
  [s]
  (str/replace s #"\x1b\[[0-9;]*m" ""))

(deftest disabled-expands-to-bare-form
  (reset! debug/settings (assoc @debug/settings :enabled? false))
  (is (= '(inc x) (macroexpand-1 '(aoc-clj-elf.debug/dbg (inc x))))))

(deftest returns-value-and-prints-label
  ;; enabled (the default) when this file was loaded
  (let [out (strip (with-out-str (is (= 3 (dbg (+ 1 2))))))]
    (is (str/includes? out "debug_test.clj:"))
    (is (str/includes? out "(+ 1 2) =>"))
    (is (str/includes? out "3"))))

(deftest file-is-relative-to-working-directory
  (let [out (strip (with-out-str (dbg 1)))]
    (is (str/includes? out "[test/aoc_clj_elf/debug_test.clj:"))))

(deftest works-in-thread-last
  (let [out (strip (with-out-str
                     (is (= 6 (->> (range 3) (map inc) dbg (reduce +))))))]
    (is (str/includes? out "(map inc (range 3)) =>"))
    (is (str/includes? out "(1 2 3)"))))

(deftest evaluates-form-once
  (let [n (atom 0)]
    (with-out-str (dbg (swap! n inc)))
    (is (= 1 @n))))

(deftest falsey-values-returned
  (with-out-str
    (is (nil? (dbg nil)))
    (is (false? (dbg false)))))

(deftest infinite-seq-is-truncated
  (let [out (strip (with-out-str (is (= [1 2] (take 2 (dbg (cycle [1 2])))))))]
    (is (str/includes? out "..."))))

(deftest pretty-vs-single-line
  (let [big (vec (range 40))]
    (reset! debug/settings (assoc @debug/settings :pretty? true))
    (is (< 2 (count (str/split-lines (strip (with-out-str (debug/print-debug "[x] big =>" {:a big :b big})))))))
    (reset! debug/settings (assoc @debug/settings :pretty? false))
    (is (= 1 (count (str/split-lines (strip (with-out-str (debug/print-debug "[x] big =>" {:a big :b big})))))))))

(deftest configure-sets-flags
  (is (= [false true] ((juxt :enabled? :pretty?) (debug/configure! {}))))
  (is (= [true false] ((juxt :enabled? :pretty?) (debug/configure! {:debug true :pretty false})))))

(deftest pretty-mode-respects-depth-limit
  (reset! debug/settings (assoc @debug/settings :pretty? true :print-level 2))
  (let [out (strip (with-out-str (debug/print-debug "[x] v =>" [[[[1]]]])))]
    (is (not (str/includes? out "1")))
    (is (str/includes? out "#"))))

(deftest infinitely-nested-value-does-not-throw
  (let [nest (fn nest [] (lazy-seq (cons (nest) nil)))
        out (strip (with-out-str (debug/print-debug "[x] v =>" (nest))))]
    (is (str/includes? out "#"))))

(deftest long-strings-are-shortened
  (let [out (strip (with-out-str (debug/print-debug "[x] v =>" (apply str (repeat 3000 "x")))))]
    (is (< (count out) 1200))
    (is (str/includes? out "3000 chars"))))

(deftest dbg-still-returns-the-full-value
  (let [s (apply str (repeat 3000 "x"))]
    (with-out-str (is (= s (dbg s))))))

(deftest shortening-keeps-sorted-order
  (reset! debug/settings (assoc @debug/settings :pretty? false))
  (let [m (into (sorted-map) (map vector (range 20) (range 20)))
        out (strip (with-out-str (debug/print-debug "[x] v =>" m)))]
    (is (str/includes? out "{0 0, 1 1, 2 2, 3 3, 4 4, 5 5, 6 6, 7 7, 8 8, 9 9, 10 10"))))
