(ns aoc-clj-elf.grid
  "Grid visualisation for puzzle solutions. `render` returns a grid as a
  string; `show` draws it and, in a session with a terminal, waits for a key
  between steps."
  (:require [clojure.string :as str]
            [aoc-clj-elf.debug :as debug]
            [aoc-clj-elf.grid.frame :as frame]
            [aoc-clj-elf.grid.pixels :as pixels]
            [aoc-clj-elf.grid.spec :as spec]
            [aoc-clj-elf.grid.term :as term]))

(defn- ansi-opts? [opts]
  (boolean (or (:color opts) (some :color (:layers opts)))))

(defn render
  "Returns the grid as a string, one line per row, no size limit. Uses ANSI
  colour only when `:color` or a layer `:color` is given."
  [grid opts]
  (spec/check-opts! opts)
  (:text (frame/text (frame/prepare grid opts) opts
                     {:max-width Long/MAX_VALUE :max-height Long/MAX_VALUE
                      :ansi? (ansi-opts? opts)})))

;; Session

(defonce ^{:doc "Stepping state. `:term` nil means plain mode (frames printed
  to *out*, no waiting). `:captured` is the StringWriter holding *out*/*err*
  while a terminal session is active."}
  session
  (atom {:term nil :active? false :step 0 :stopped? false :continuing? false
         :captured nil}))

(defonce ^:private capture-target
  ;; Shared by the switch writers bound in `with-session`: nil writes through
  (atom nil))

(defonce ^:private real-out
  ;; The *out* that `with-session` was entered with, for `end-session!`
  (atom nil))

(def ^:private plain-width 80)
(def ^:private max-tail 10)
(def ^:private erase-line "\u001b[K")

(defn end-session!
  "If a terminal session is active: leaves the alternate screen, stops
  capturing, and prints the captured output and `Grid: N steps shown` to the
  real output. Always resets the step count and the stopped/continuing state.
  Safe to call any time."
  []
  (let [[old] (swap-vals! session assoc :step 0 :stopped? false
                          :continuing? false :active? false :captured nil)]
    (when (:active? old)
      (try
        ((:leave! (:term old)))
        (finally
          (reset! capture-target nil)
          (let [s (str (:captured old))]
            (binding [*out* (or @real-out *out*)]
              (when (seq s)
                (print s)
                (when-not (str/ends-with? s "\n") (newline)))
              (println (str "Grid: " (:step old)
                            (if (= 1 (:step old)) " step" " steps") " shown"))
              (flush)))))))
  nil)

(defn call-with-session
  "Function behind `with-session`"
  [{:keys [term]} f]
  (let [out *out*
        err *err*]
    (reset! real-out out)
    (reset! capture-target nil)
    (swap! session assoc :term term)
    (letfn [(end! []
              (try
                (end-session!)
                (finally
                  (swap! session assoc :term nil)
                  (reset! real-out nil))))]
      (let [result (try
                     (binding [*out* (term/switch-writer out capture-target)
                               *err* (term/switch-writer err capture-target)]
                       (f))
                     (catch Throwable body-error
                       ;; keep the solution's own exception if ending fails too
                       (try
                         (end!)
                         (catch Throwable end-error
                           (.addSuppressed body-error end-error)))
                       (throw body-error)))]
        (end!)
        result))))

(defmacro with-session
  "Runs `body` with `:term` (nil for plain mode) as the session terminal.
  *out* and *err* are captured while a grid is on screen. Afterwards the
  terminal is restored and captured output printed (see `end-session!`), also
  when `body` throws."
  [opts & body]
  `(call-with-session ~opts (fn [] ~@body)))

;; Status line

(defn- one-line [s]
  (str/replace s #"[\r\n]+" " "))

(defn- legend [layers]
  (for [{c :char label :label} layers
        :when label]
    (if (or (char? c) (string? c)) (str c " " label) label)))

(defn- status-line
  [step opts {:keys [interactive? clipped? too-large? dropped width]}]
  ;; notes come before info and legend so they survive the cut to width
  (let [s (str "step " step
               (when too-large? "  (too large for pixels)")
               (when (and clipped? (not too-large?)) "  (clipped: try :mode :pixels)")
               (when (pos? dropped) (str "  (" dropped " points off screen)"))
               (when (contains? opts :info)
                 (str " · " (one-line (pr-str (:info opts)))))
               (apply str (map #(str " · " (one-line %)) (legend (:layers opts))))
               (when interactive? "  [space] next  [c] continue  [q] stop showing"))]
    (if (> (count s) width) (subs s 0 width) s)))

;; Drawing

(defn- show-plain [step grid opts]
  (let [prepared (frame/prepare grid opts)
        {:keys [text]} (frame/text prepared opts
                                   {:max-width Long/MAX_VALUE
                                    :max-height Long/MAX_VALUE
                                    :ansi? (ansi-opts? opts)})]
    (when (seq text) (println text))
    (println (status-line step opts {:dropped (:dropped prepared)
                                     :width plain-width}))
    (flush)))

(defn- expand-tabs
  "Replaces tabs with spaces up to the next multiple of 8 columns"
  [s]
  (if-not (str/includes? s "\t")
    s
    (let [sb (StringBuilder.)]
      (doseq [c s]
        (if (= c \tab)
          (dotimes [_ (- 8 (mod (.length sb) 8))] (.append sb \space))
          (.append sb c)))
      (str sb))))

(defn- capture-end
  "The last `size` chars of the capture buffer, starting at a line start"
  [^java.io.StringWriter captured size]
  (if-not captured
    ""
    ;; CharSequence: babashka only allows StringBuffer's methods through it
    (let [^CharSequence buf (.getBuffer captured)
          len (.length buf)
          start (max 0 (- len size))
          s (str (.subSequence buf start len))]
      (if (or (zero? start) (= \newline (.charAt buf (dec start))))
        s
        (if-let [i (str/index-of s "\n")] (subs s (inc i)) "")))))

(defn- tail-lines
  "The last `n` non-empty captured lines, colour codes removed, tabs
  expanded, cut to `cols`. Only the end of the capture is read."
  [captured n cols]
  (->> (str/split-lines (capture-end captured (* max-tail (inc cols))))
       (map #(expand-tabs (str/replace % #"\u001b\[[0-9;]*m" "")))
       (remove str/blank?)
       (take-last n)
       (map #(if (> (count %) cols) (subs % 0 cols) %))))

(defn- pixel-frame
  "The Kitty string for the prepared frame, sized to the area `cols` x
  `avail-rows`, and the number of terminal rows it covers. Nil without bounds."
  [prepared opts cols avail-rows]
  (when (:bounds prepared)
    (let [image (pixels/rgb-bytes prepared opts)
          [c r] (pixels/fit [(:width image) (:height image)] [cols avail-rows])]
      {:text (pixels/kitty image {:cols c :rows r}) :rows r})))

(defn- frame-write
  "The text for one frame: the grid sized to the terminal, the status line,
  and the last captured lines that fit (leaving the grid at least one row)"
  [step grid opts term captured]
  (let [[cols rows] ((:size term))
        tail (tail-lines captured (min max-tail (max 0 (- rows 2))) cols)
        avail-rows (max 1 (- rows 1 (count tail)))
        prepared (frame/prepare grid opts)
        too-large? (and (= :pixels (:mode opts)) (:bounds prepared)
                        (pixels/too-large? (:bounds prepared)))
        status (fn [clipped?]
                 (status-line step opts {:interactive? true :clipped? clipped?
                                         :too-large? too-large?
                                         :dropped (:dropped prepared) :width cols}))
        tail-str (apply str (map #(str "\n" % erase-line) tail))]
    (if-let [{img :text img-rows :rows}
             (when (and (= :pixels (:mode opts)) (not too-large?))
               (pixel-frame prepared opts cols avail-rows))]
      ;; the image doesn't move the cursor: put it under the image by hand
      (str term/sync-start term/home img
           "\u001b[" (inc img-rows) ";1H"
           (status false) erase-line tail-str
           term/clear-below term/sync-end)
      (let [{:keys [text clipped?]} (frame/text prepared opts
                                                {:max-width cols
                                                 :max-height (max 0 (- rows 1 (count tail)))
                                                 :ansi? true})]
        ;; every line erases to its end, so a narrower frame leaves nothing behind
        (str term/sync-start term/home
             (when (seq text)
               (str/join "\n" (map #(str % erase-line) (str/split-lines text))))
             term/clear-below
             (when (seq text) "\n") (status clipped?) erase-line
             tail-str
             term/sync-end)))))

(defn- wait-for-key
  "Continuing: sleeps `:delay-ms` and goes back to stepping if a key was
  pressed. Stepping: waits for a key; `c` continues, `q` stops, others go on."
  [term opts]
  (if (:continuing? @session)
    (let [delay (or (:delay-ms opts) 0)]
      (when (pos? delay) (Thread/sleep (long delay)))
      (when ((:key-ready? term))
        ((:read-key term))
        (swap! session assoc :continuing? false)))
    (case ((:read-key term))
      \c (swap! session assoc :continuing? true)
      \q (swap! session assoc :stopped? true)
      nil)))

(defn- show-interactive [step grid opts term]
  (when-not (:active? @session)
    ((:enter! term))
    (let [sw (java.io.StringWriter.)]
      (swap! session assoc :active? true :captured sw)
      (reset! capture-target sw)))
  ((:write term) (frame-write step grid opts term (:captured @session)))
  (wait-for-key term opts))

(defn show*
  "Runtime of `show`: draws `grid` and, with a session terminal, waits for a
  key. Returns nil."
  [grid opts]
  (when-not (:stopped? @session)
    (let [{:keys [step term]} (swap! session update :step inc)]
      (spec/check-opts! opts)
      (if term
        (show-interactive step grid opts term)
        (show-plain step grid opts))))
  nil)

(defmacro show
  "Draws `grid` with `opts` as one step and returns `grid`. With a terminal
  session (`bb aoc solve --debug`) it waits for a key: space/enter next, `c`
  continue, `q` stop showing. Otherwise prints the frame to *out*. When
  debugging is off as the code is loaded, expands to just `grid`. Literal
  options are checked when the code is loaded."
  [grid opts]
  (if-not (:enabled? @debug/settings)
    grid
    (do
      (when (spec/constant-form? opts)
        (try
          (spec/check-opts! opts)
          (catch clojure.lang.ExceptionInfo e
            (let [line (or (:line (meta &form)) (:line (meta grid)))
                  file (#'debug/source-file *file*)]
              (throw (ex-info (str "[" file (when line (str ":" line)) "] "
                                   (ex-message e))
                              (ex-data e)
                              e))))))
      `(let [g# ~grid]
         (show* g# ~opts)
         g#))))
