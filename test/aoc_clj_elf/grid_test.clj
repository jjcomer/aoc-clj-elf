(ns aoc-clj-elf.grid-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is use-fixtures]]
            [aoc-clj-elf.debug :as debug]
            [aoc-clj-elf.grid :as grid :refer [show]]
            [aoc-clj-elf.grid.term :as term]
            [aoc-clj-elf.runner :as runner]))

(use-fixtures :each
  (fn [t]
    (let [saved @debug/settings]
      (try (t)
           (finally
             (reset! debug/settings saved)
             (with-out-str (grid/end-session!))
             (swap! grid/session assoc :term nil))))))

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

(deftest row-col-point-map-base
  (is (= "bac" (grid/render {[0 0] \b [0 1] \a [0 2] \c} {:coords :row-col})))
  ;; non-square, with a layer at [row 1, col 2]
  (is (= "abc\nd X" (grid/render {[0 0] \a [0 1] \b [0 2] \c [1 0] \d}
                                  {:coords :row-col
                                   :layers [{:points #{[1 2]} :char \X}]})))
  (is (= "# #" (grid/render #{[0 0] [0 2]} {:coords :row-col}))))

(deftest render-layer-options-forgiving
  (is (= ".." (grid/render [".."] {:layers [{:points nil :char \X}]})))
  (is (= "X." (grid/render [".."] {:layers (for [p [[0 0]]] {:points #{p} :char \X})})))
  (is (= ".X" (grid/render [".."] {:layers [(when false {:points #{[0 0]}})
                                            {:points #{[1 0]} :char \X}]}))))

(deftest unknown-colour-from-fn-throws
  (doseq [c ["red" :purple]]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #":orange"
                          (grid/render ["a"] {:color (constantly c)})))
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #":orange"
                          (grid/render ["a"] {:layers [{:points #{[0 0]} :color (constantly c)}]}))))
  (is (str/includes? (grid/render ["a"] {:color (constantly :gray)}) "\u001b[38;2;140;140;140m")))

(deftest render-border
  (is (= "┌──┐\n│ab│\n│cd│\n└──┘" (grid/render ["ab" "cd"] {:border true})))
  (is (= "ab\ncd" (grid/render ["ab" "cd"] {})))
  (is (= "ab\ncd" (grid/render ["ab" "cd"] {:border false}))))

(deftest render-border-outside-point-beyond-border
  ;; the outside point sits just right of the border; border rows have a
  ;; space in that margin column
  (is (= "┌─┐ \n│.│X\n└─┘ "
         (grid/render ["."] {:border true :layers [{:points #{[1 0]} :char \X}]}))))

(deftest render-border-margin-rows
  ;; border gaps beside margin rows/columns are blank, outside cells shaded
  (is (= " ░ X\n┌─┐ \n│.│░\n└─┘ "
         (grid/render ["."] {:border true :layers [{:points #{[1 -1]} :char \X}]}))))

(deftest render-border-ansi-grey
  (let [s (grid/render ["."] {:border true :layers [{:points #{[1 0]} :char \X :color :red}]})]
    (is (str/includes? s "\u001b[38;2;110;110;110m┌"))
    (is (str/includes? s "\u001b[38;2;110;110;110m│"))))

(deftest render-border-empty-grid
  (is (= "X" (grid/render #{} {:border true :layers [{:points #{[0 0]} :char \X}]}))))

(deftest render-lazy-seq-of-vectors
  (is (= "#.\n.#" (grid/render (map vec ["#." ".#"]) {}))))

;; show and the session

(defn- fake-term
  "A term whose :read-key pops `keys` (then \\space). Returns [term calls].
  `::queue` holds the keys not read yet; `queued-ready` makes :key-ready?
  report them like a real terminal."
  [keys]
  (let [calls (atom {:writes [] :reads 0 :enter 0 :leave 0})
        q (atom (vec keys))]
    [{:write #(swap! calls update :writes conj %)
      :read-key (fn []
                  (swap! calls update :reads inc)
                  (let [k (first @q)]
                    (swap! q #(vec (rest %)))
                    (or k \space)))
      :key-ready? (constantly false)
      :size (constantly [40 12])
      :enter! #(swap! calls update :enter inc)
      :leave! #(swap! calls update :leave inc)
      ::queue q}
     calls]))

(defn- queued-ready
  "`t` with :key-ready? true while keys are queued"
  [t]
  (assoc t :key-ready? #(boolean (seq @(::queue t)))))

(def ^:private erase-line "\u001b[K")

(defn- status-and-tail-raw
  "The text after the frame in a frame write: status line then captured tail"
  [w]
  (let [after (subs w (+ (str/index-of w term/clear-below) (count term/clear-below)))]
    (str/replace (subs after 0 (str/index-of after term/sync-end)) #"^\n" "")))

(defn- status-and-tail
  "As `status-and-tail-raw`, without the erase-line codes"
  [w]
  (str/replace (status-and-tail-raw w) erase-line ""))

(defn- frame-raw
  "The frame rows of a frame write"
  [w]
  (subs w (+ (str/index-of w term/home) (count term/home))
        (str/index-of w term/clear-below)))

(defn- frame-of
  "The frame rows of a frame write, without colour or erase-line codes"
  [w]
  (str/replace (frame-raw w) #"\x1b\[[0-9;]*[mK]" ""))

(deftest disabled-show-is-bare-form
  (reset! debug/settings (assoc @debug/settings :enabled? false))
  (is (= 'g (macroexpand-1 '(aoc-clj-elf.grid/show g {})))))

(deftest show-returns-grid
  (let [out (with-out-str (is (= ["#"] (show ["#"] {}))))]
    (is (str/includes? out "#"))
    (is (str/includes? out "step 1"))))

(deftest plain-mode-doesnt-wait
  (let [out (with-out-str (dotimes [_ 3] (show ["#"] {})))]
    (is (= ["┌─┐" "│#│" "└─┘" "step 1" "┌─┐" "│#│" "└─┘" "step 2" "┌─┐" "│#│" "└─┘" "step 3"]
           (str/split-lines out)))))

(deftest show-plain-border-default-on
  (is (= "┌─┐\n│#│\n└─┘\nstep 1\n" (with-out-str (show ["#"] {}))))
  (is (= "#\nstep 2\n" (with-out-str (show ["#"] {:border false})))))

(deftest show-interactive-border
  (let [[t calls] (fake-term [])]
    (with-out-str
      (grid/with-session {:term t}
        (show ["#"] {})
        (show ["#"] {:border false})))
    (is (= "┌─┐\n│#│\n└─┘\n" (frame-of (first (:writes @calls)))))
    (is (= "#\n" (frame-of (second (:writes @calls)))))))

(deftest typed-ahead-keys-each-count
  (let [[t calls] (fake-term [\space \space])
        t (queued-ready t)
        left (atom nil)]
    (with-out-str
      (grid/with-session {:term t}
        (show ["#"] {})
        (reset! left (count @(::queue t)))
        (show ["#"] {})))
    (is (= 1 @left))
    (is (= 2 (:reads @calls)))))

(deftest plain-status-has-info-legend-and-dropped
  (let [out (with-out-str
              (show ["."] {:info {:dir :up}
                           :layers [{:points #{[0 0]} :char \^ :label "guard"}
                                    {:points #{[0 0]} :char (constantly \X) :label "seen"}
                                    {:points #{[500 0]}}]}))]
    (is (str/includes? out "step 1  (1 points off screen) · {:dir :up} · ^ guard · seen\n"))
    (is (not (str/includes? out "[space]")))))

(deftest interactive-steps-and-redraws
  (let [[t calls] (fake-term [\space \space])]
    (with-out-str
      (grid/with-session {:term t}
        (show ["#"] {})
        (show ["#"] {})))
    (let [{:keys [writes enter reads]} @calls]
      (is (= 1 enter))
      (is (= 2 (count writes) reads))
      (is (every? #(str/starts-with? % term/sync-start) writes))
      (is (every? #(str/includes? % term/home) writes))
      (is (str/includes? (second writes) "step 2"))
      ;; the keys help is cut at the term's 40 columns
      (is (str/includes? (second writes) "step 2  [space] next  [c] continue  [q]")))))

(deftest q-stops-showing
  (let [[t calls] (fake-term [\q])]
    (with-out-str
      (grid/with-session {:term t}
        (dotimes [_ 3] (show ["#"] {}))
        (is (= 1 (count (:writes @calls))))
        (grid/end-session!)
        (show ["#"] {})))
    (let [{:keys [writes enter leave]} @calls]
      (is (= 2 (count writes)))
      (is (str/includes? (second writes) "step 1"))
      (is (= 2 enter leave)))))

(deftest continue-mode
  (let [[t calls] (fake-term [\c])]
    (with-out-str
      (grid/with-session {:term t}
        (dotimes [_ 3] (show ["#"] {}))))
    (is (= 3 (count (:writes @calls))))
    (is (= 1 (:reads @calls)))))

(deftest key-while-continuing-returns-to-stepping
  (let [[t calls] (fake-term [\c])
        t (queued-ready t)]
    (with-out-str
      (grid/with-session {:term t}
        (show ["#"] {})
        ;; a key pressed while continuing
        (swap! (::queue t) conj \x)
        (show ["#"] {})
        (show ["#"] {})))
    ;; c, then x read while continuing, then a blocking read on the third
    (is (= 3 (:reads @calls)))))

(deftest capture-and-replay
  (let [[t calls] (fake-term [])
        out (with-out-str
              (grid/with-session {:term t}
                (show ["#"] {})
                (println "hello")
                (binding [*out* *err*] (println "warn"))
                (show ["#"] {})))
        writes (:writes @calls)]
    (is (str/includes? (status-and-tail (second writes)) "hello\nwarn"))
    (is (not (str/includes? (first writes) "hello")))
    (is (= "hello\nwarn\nGrid: 2 steps shown\n" out))))

(deftest exception-restores
  (let [[t calls] (fake-term [])
        out (java.io.StringWriter.)]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"boom"
                          (binding [*out* out]
                            (grid/with-session {:term t}
                              (show ["#"] {})
                              (println "before")
                              (throw (ex-info "boom" {}))))))
    (is (= 1 (:leave @calls)))
    (is (= "before\nGrid: 1 step shown\n" (str out)))
    (is (nil? (:term @grid/session)))
    (is (false? (:active? @grid/session)))))

(deftest plain-session-prints-no-count
  (is (= "┌─┐\n│#│\n└─┘\nstep 1\n"
         (with-out-str (grid/with-session {:term nil} (show ["#"] {}))))))

(deftest end-session-safe-any-time
  (is (= "" (with-out-str (grid/end-session!) (grid/end-session!)))))

(deftest long-info-one-line
  (let [[t calls] (fake-term [])
        info (apply str (take 500 (cycle "abcd\nefg")))]
    (with-out-str
      (grid/with-session {:term t}
        (show ["#"] {:info info})))
    (let [status (status-and-tail (first (:writes @calls)))]
      (is (str/starts-with? status "step 1 · "))
      (is (not (str/includes? status "\n")))
      (is (<= (count status) 40)))))

(deftest frame-fits-term-with-tail
  (let [[t calls] (fake-term [])
        t (assoc t :size (constantly [100 12]))
        big (vec (repeat 30 (apply str (repeat 60 "."))))
        small (vec (repeat 3 "..."))]
    (with-out-str
      (grid/with-session {:term t}
        (show ["#"] {})
        (dotimes [i 12] (println "line" i))
        (show big {:border false})
        (show small {:border false})))
    ;; the grid is sized first: 11 rows + status, no room for the tail
    (let [w (nth (:writes @calls) 1)
          rows (str/split-lines (frame-of w))
          tail (str/split-lines (status-and-tail w))]
      (is (= 11 (count rows)))
      (is (= 1 (count tail)))
      (is (str/includes? (first tail) "(clipped: try :mode :pixels)"))
      (is (= 60 (count (first rows)))))
    ;; a 3-row grid leaves 12 - 1 - 3 = 8 rows for the tail
    (let [w (nth (:writes @calls) 2)
          tail (str/split-lines (status-and-tail w))]
      (is (= 3 (count (str/split-lines (frame-of w)))))
      (is (= 9 (count tail)))
      (is (= "line 11" (last tail))))))

(deftest output-does-not-take-rows-from-grid
  (let [[t calls] (fake-term [])
        g (vec (repeat 11 "."))]
    (with-out-str
      (grid/with-session {:term t}
        (show ["#"] {})
        (println "hello")
        (show g {:border false})))
    (let [w (second (:writes @calls))]
      (is (= 11 (count (str/split-lines (frame-of w)))))
      (is (not (str/includes? w "clipped"))))))

(deftest plain-session-leaves-out-alone
  (let [outer-out *out*
        outer-err *err*]
    (is (true? (grid/with-session {:term nil}
                 (and (identical? *out* outer-out) (identical? *err* outer-err)))))))

(deftest q-leaves-screen-at-once
  (let [[t calls] (fake-term [\space \q])
        seen (atom nil)
        out (with-out-str
              (grid/with-session {:term t}
                (show ["#"] {})
                (println "before")
                (show ["#"] {})
                ;; q: the screen is restored and output flows again
                (reset! seen (select-keys @calls [:leave :writes]))
                (println "after")
                (show ["#"] {})))]
    (is (= 1 (:leave @seen)))
    (is (= 2 (count (:writes @seen))))
    (is (= 2 (count (:writes @calls))))
    (is (= 1 (:leave @calls)))
    (is (= "before\nafter\nGrid: 2 steps shown\n" out))))

(deftest arrow-key-is-one-key
  (let [[t calls] (fake-term [\u001b \[ \A])
        t (queued-ready t)]
    (with-out-str
      (grid/with-session {:term t}
        (show ["#"] {})
        (swap! (::queue t) conj \q)
        (dotimes [_ 2] (show ["#"] {}))))
    ;; ESC [ A is one step, then q stops
    (is (= 2 (count (:writes @calls))))))

(deftest frame-cut-to-term-width
  (let [[t calls] (fake-term [])]
    (with-out-str
      (grid/with-session {:term t}
        (show [(apply str (repeat 60 "."))] {})))
    ;; border rows included
    (is (= [40 40 40] (map count (str/split-lines (frame-of (first (:writes @calls)))))))))

(deftest literal-opts-checked-at-load
  (reset! debug/settings (assoc @debug/settings :enabled? true))
  ;; the JVM compiler wraps macro exceptions, so look down the cause chain
  (let [e (try (macroexpand-1 '(aoc-clj-elf.grid/show g {:mode :pixel}))
               nil
               (catch Exception e e))
        msgs (map ex-message (take-while some? (iterate ex-cause e)))]
    (is (some #(and % (str/includes? % "Invalid grid options")
                    (str/includes? % ":mode")) msgs)))
  (is (some? (macroexpand-1 '(aoc-clj-elf.grid/show g {:mode :pixels})))))

(deftest literal-opts-error-has-file-and-line
  (reset! debug/settings (assoc @debug/settings :enabled? true))
  (let [form (with-meta '(aoc-clj-elf.grid/show g {:mode :pixel}) {:line 42})
        e (try (macroexpand-1 form) nil (catch Exception e e))
        msgs (keep ex-message (take-while some? (iterate ex-cause e)))]
    (is (some #(re-find #"^\[[^\]]*:42\] Invalid grid options" %) msgs))))

(deftest every-row-erases-first
  (let [[t calls] (fake-term [])]
    (with-out-str
      (grid/with-session {:term t}
        (show ["###" "###"] {})
        (println "out")
        (show ["#"] {})))
    (let [w (second (:writes @calls))
          lines (concat (str/split (frame-raw w) #"\n")
                        (str/split-lines (status-and-tail-raw w)))]
      ;; 3 bordered frame rows, status, "out"
      (is (= 5 (count lines)))
      ;; nothing stale: every line is erased before it is drawn
      (is (every? #(str/starts-with? % erase-line) lines)))))

(deftest full-width-row-keeps-last-column
  (let [[t calls] (fake-term [])
        row (str (apply str (repeat 39 ".")) "X")]
    (with-out-str
      (grid/with-session {:term t}
        (show [row] {})))
    (let [w (first (:writes @calls))]
      ;; no erase right after a full-width row (it would hit the last column)
      (is (not (str/includes? w (str "X" erase-line))))
      (is (not (str/includes? w (str "X" term/clear-below)))))))

(deftest clipped-note-survives-narrow-term-and-long-info
  (let [[t calls] (fake-term [])]
    (with-out-str
      (grid/with-session {:term t}
        (show [(apply str (repeat 60 "."))] {:info (apply str (repeat 100 "x"))})))
    (let [status (status-and-tail (first (:writes @calls)))]
      (is (str/starts-with? status "step 1  (clipped: try :mode :pixels) · "))
      (is (= 40 (count status))))))

(deftest keys-help-last
  (let [[t calls] (fake-term [])
        t (assoc t :size (constantly [200 12]))]
    (with-out-str
      (grid/with-session {:term t}
        (show ["."] {:info 1 :layers [{:points #{[9 0]} :char \G :label "g"}]})))
    (is (= "step 1 · 1 · G g  [space] next  [c] continue  [q] stop showing"
           (status-and-tail (first (:writes @calls)))))))

(deftest one-step-is-singular
  (let [[t _] (fake-term [])]
    (is (= "Grid: 1 step shown\n"
           (with-out-str (grid/with-session {:term t} (show ["#"] {})))))))

(deftest body-exception-wins-over-leave-failure
  (let [[t _] (fake-term [])
        t (assoc t :leave! #(throw (ex-info "leave failed" {})))
        e (try
            (with-out-str
              (grid/with-session {:term t}
                (show ["#"] {})
                (throw (ex-info "boom" {}))))
            nil
            (catch Exception e e))]
    (is (= "boom" (ex-message e)))
    (is (= ["leave failed"] (map ex-message (.getSuppressed ^Throwable e))))
    (is (nil? (:term @grid/session)))))

(deftest tail-expands-tabs
  (let [[t calls] (fake-term [])]
    (with-out-str
      (grid/with-session {:term t}
        (show ["#"] {})
        (println "a\tb")
        (show ["#"] {})))
    (is (str/ends-with? (status-and-tail (second (:writes @calls))) "\na       b"))))

(deftest tail-reads-only-the-end-of-the-capture
  (let [[t calls] (fake-term [])]
    (with-out-str
      (grid/with-session {:term t}
        (show ["#"] {})
        (println (apply str (repeat 5000 "y")))
        (println "one")
        (println "two")
        (show ["#"] {})))
    ;; the long line starts before the scanned window, so it is not shown
    (is (= ["one" "two"] (rest (str/split-lines (status-and-tail (second (:writes @calls)))))))))

;; Runner integration

(defn- activate!
  "Makes the session look active on `t`, so end-session! calls its :leave!"
  [t]
  (swap! grid/session assoc :term t :active? true :captured (java.io.StringWriter.)))

(deftest grid-term-off-without-debug
  (is (nil? (runner/grid-term {}))))

(deftest report-hook-ends-session-before-failure
  (let [[t _] (fake-term [])
        order (atom [])
        hooked (runner/grid-report-hook (fn [m] (swap! order conj [:report (:type m)])))
        t (assoc t :leave! #(swap! order conj :leave))]
    (doseq [type [:fail :error]]
      (reset! order [])
      (activate! t)
      (with-out-str (hooked {:type type}))
      (is (= [:leave [:report type]] @order)))))

(deftest report-hook-ends-after-test-var
  (let [[t _] (fake-term [])
        order (atom [])
        hooked (runner/grid-report-hook (fn [m] (swap! order conj [:report (:type m)])))
        t (assoc t :leave! #(swap! order conj :leave))]
    (activate! t)
    (with-out-str (hooked {:type :end-test-var}))
    (is (= [[:report :end-test-var] :leave] @order))))

(deftest report-hook-leaves-other-events-alone
  (let [[t calls] (fake-term [])
        seen (atom [])
        hooked (runner/grid-report-hook #(swap! seen conj (:type %)))]
    (activate! t)
    (hooked {:type :pass})
    (is (= [:pass] @seen))
    (is (zero? (:leave @calls)))))

(deftest run-test-ns-uses-report-hook
  ;; a throwaway namespace with one failing test, run quietly
  (let [ns-sym 'aoc-clj-elf.grid-test.failing
        [t calls] (fake-term [])]
    (binding [*ns* (create-ns ns-sym)]
      (refer-clojure)
      (eval '(clojure.test/deftest failing (clojure.test/is (= 1 2)))))
    (activate! t)
    (binding [clojure.test/*test-out* (java.io.StringWriter.)]
      (with-out-str (runner/run-test-ns ns-sym)))
    ;; the failure and the end of the test var each ended the session
    (is (= 1 (:leave @calls)))
    (is (not (:active? @grid/session)))
    (remove-ns ns-sym)))

(deftest template-requires-grid
  (is (str/includes? (slurp (clojure.java.io/resource "solution.template"))
                     "[aoc-clj-elf.grid :as grid]")))
