(ns aoc-clj-elf.grid-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [aoc-clj-elf.grid :as grid]))

(deftest render-strings
  (is (= "#.\n.#" (grid/render ["#." ".#"] {}))))

(deftest render-booleans
  (is (= "#." (grid/render [[true false]] {}))))

(deftest layer-wins
  (is (= "B" (grid/render ["."] {:layers [{:points #{[0 0]} :char \A}
                                          {:points #{[0 0]} :char \B}]}))))

(deftest point-map-layer-char-fn
  (is (= "3" (grid/render ["."] {:layers [{:points {[0 0] 3}
                                           :char (fn [v] (char (+ 48 v)))}]}))))

(deftest outside-shading-plain
  (is (= ".░G" (grid/render ["."] {:layers [{:points #{[2 0]} :char \G}]}))))

(deftest row-col
  (is (= "..\nX." (grid/render [".." ".."] {:coords :row-col
                                            :layers [{:points #{[1 0]} :char \X}]}))))

(deftest ansi-colour
  (is (str/includes? (grid/render ["a"] {:color (constantly :red)}) "\u001b[38;2;")))

(deftest empty-grid
  (is (= "" (grid/render [] {}))))

(deftest ragged
  (is (= "ab  \nabcd" (grid/render ["ab" "abcd"] {}))))
