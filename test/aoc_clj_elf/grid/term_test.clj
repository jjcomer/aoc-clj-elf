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

(defn- fake-open
  "Open a term with recording fakes. Returns [term events]."
  [{:keys [stty out] :or {stty (fn [& _] "")}}]
  (let [events (atom [])
        t (term/open {:stty (fn [& args]
                              (swap! events conj (vec (cons :stty args)))
                              (apply stty args))
                      :out (or out (java.io.ByteArrayOutputStream.))
                      :in (java.io.ByteArrayInputStream. (byte-array 0))
                      :add-hook (fn [_] (swap! events conj [:hook]))})]
    [t events]))

(deftest enter-registers-hook-first
  (let [[t events] (fake-open {:stty (fn [& args] (if (= ["-g"] (vec args)) "saved" ""))})]
    ((:enter! t))
    (is (= [[:hook] [:stty "-g"] [:stty "-icanon" "-echo" "min" "1"]] @events))
    ((:enter! t))
    (is (= 3 (count @events)) "second enter! does nothing")))

(deftest leave-restores-once
  (let [[t events] (fake-open {:stty (fn [& args] (if (= ["-g"] (vec args)) "saved" ""))})]
    ((:enter! t))
    ((:leave! t))
    ((:leave! t))
    (is (= 1 (count (filter #{[:stty "saved"]} @events))))))

(deftest leave-restores-stty-when-write-throws
  (let [stty-calls (atom [])
        fail? (atom false)
        bad (proxy [java.io.OutputStream] []
              (write [& _] (when @fail? (throw (java.io.IOException. "boom"))))
              (flush [] nil))
        t (term/open {:stty (fn [& args]
                              (swap! stty-calls conj (vec args))
                              (if (= ["-g"] (vec args)) "saved" ""))
                      :out bad
                      :in (java.io.ByteArrayInputStream. (byte-array 0))
                      :add-hook (fn [_])})]
    ((:enter! t))
    (reset! fail? true)
    (is (thrown? java.io.IOException ((:leave! t))))
    (is (some #{["saved"]} @stty-calls))))

(deftest failing-stty-g-makes-enter-throw
  (let [[t events] (fake-open {:stty (fn [& args]
                                       (when (= ["-g"] (vec args))
                                         (throw (ex-info "stty failed" {})))
                                       "")})]
    (is (thrown? Exception ((:enter! t))))
    (is (not-any? #(= [:stty "-icanon" "-echo" "min" "1"] %) @events))
    ((:leave! t))
    (is (not-any? #(= [:stty ""] %) @events) "nothing to restore")))

(deftest size-parses-and-falls-back
  (let [[t _] (fake-open {:stty (fn [& _] "50 120")})]
    (is (= [120 50] ((:size t)))))
  (let [[t _] (fake-open {:stty (fn [& _] (throw (ex-info "fail" {})))})]
    (is (= [80 24] ((:size t)))))
  (let [[t _] (fake-open {:stty (fn [& _] "garbage")})]
    (is (= [80 24] ((:size t))))))
