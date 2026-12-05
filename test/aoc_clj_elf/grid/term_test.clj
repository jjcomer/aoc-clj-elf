(ns aoc-clj-elf.grid.term-test
  (:require [clojure.test :refer [deftest is testing]]
            [aoc-clj-elf.grid.term :as term]))

(deftest escapes
  (is (= "\u001b[?1049h\u001b[?25l" term/enter-alt))
  (is (= "\u001b[?25h\u001b[?1049l" term/leave-alt))
  (is (= "\u001b[?2026h" term/sync-start))
  (is (= "\u001b[?2026l" term/sync-end))
  (is (= "\u001b[H" term/home))
  (is (= "\u001b[J" term/clear-below)))

(deftest switch-writer-routes
  (let [real (java.io.StringWriter.)
        target (atom nil)
        w (term/switch-writer real target)]
    (binding [*out* w]
      (println "before")
      (let [sw (java.io.StringWriter.)]
        (reset! target sw)
        (println "captured")
        (prn {:a 1})
        (is (= "captured\n{:a 1}\n" (str sw))))
      (reset! target nil)
      (println "after")
      (flush))
    (is (= "before\nafter\n" (str real)))))

(deftest available-is-false-without-tty
  (when-not (System/console)
    (testing "no terminal, no exception"
      (is (false? (term/available?))))))
