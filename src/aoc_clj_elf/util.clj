(ns aoc-clj-elf.util
  (:import [java.time ZonedDateTime ZoneId])
  (:require [babashka.cli :as cli]))

(def aoc-zone (ZoneId/of "America/New_York"))

(def first-year 2015)

(def ^:dynamic *cmd*
  "How the user runs commands, used in hints like \"run `bb new`\". `-main` binds
  this to \"bb aoc\"; projects with one bb task per command use plain \"bb\"."
  "bb")

(defn now
  "The current time in the AoC timezone (America/New_York)"
  []
  (ZonedDateTime/now aoc-zone))

(defn get-current-year
  "Returns the current year in EST (America/New_York)"
  []
  (.getYear (now)))

(defn latest-event-year
  "The most recent year an event has started: this year in December, otherwise last year"
  ([] (latest-event-year (now)))
  ([^ZonedDateTime t]
   (if (= 12 (.getMonthValue t))
     (.getYear t)
     (dec (.getYear t)))))

(defn days-in-event
  "AoC ran 25 days per event until 2025, when it moved to 12"
  [year]
  (if (< year 2025) 25 12))

(defn todays-puzzle
  "The {:year :day} of today's puzzle, or nil when today isn't a puzzle day"
  ([] (todays-puzzle (now)))
  ([^ZonedDateTime t]
   (let [year (.getYear t)
         day (.getDayOfMonth t)]
     (when (and (= 12 (.getMonthValue t))
                (<= day (days-in-event year)))
       {:year year :day day}))))

(defn gen-solution-ns
  [year day]
  (symbol (str "y" year ".d" day)))

(defn show-help
  [spec]
  (cli/format-opts (merge spec {:order (vec (keys (:spec spec)))})))

(defn gen-spec [spec defaults]
  {:spec spec
   :exec-args defaults
   :error-fn (fn [{:keys [spec type cause msg option] :as data}]
               (if (= :org.babashka/cli type)
                 (case cause
                   :require
                   (println
                    (format "Missing required argument:\n%s\n\n%s"
                            (cli/format-opts {:spec (select-keys spec [option])})
                            (show-help {:spec spec})))
                   (println (format "%s\n\n%s" msg (show-help {:spec spec}))))
                 (throw (ex-info msg data)))
               (System/exit 1))})

(def general-input-spec
  ;; No defaults here: babashka.cli validates defaults too, and the right
  ;; defaults depend on the date, so `resolve-year-day` fills them in instead
  (gen-spec {:year {:alias :y
                    :coerce :long
                    :desc "The year of the puzzle. Defaults to the latest event"}
             :day {:alias :d
                   :coerce :long
                   :desc "The day of the puzzle. Defaults to today during the event"}
             :help {:alias :h
                    :coerce :boolean
                    :desc "Print out task help"}}
            {}))

(defn year-day-error
  "Returns an error message if year/day isn't an AoC puzzle, otherwise nil"
  [year day latest-year]
  (cond
    (not (<= first-year year latest-year))
    (format "Year must be between %d and %d (got %d)" first-year latest-year year)

    (nil? day)
    "There is no puzzle today, so please choose one with :day <DAY>"

    (not (<= 1 day (days-in-event year)))
    (format "Day must be between 1 and %d for %d (got %d)" (days-in-event year) year day)))

(defn resolve-year-day
  "Fills in the default year/day for `opts` at time `t`. Returns
  {:opts opts} on success, or {:error msg}"
  [{:keys [year day] :as opts} t]
  (let [today (todays-puzzle t)
        year (or year (latest-event-year t))
        day (or day (when (= year (:year today)) (:day today)))]
    (if-let [error (year-day-error year day (latest-event-year t))]
      {:error error}
      {:opts (assoc opts :year year :day day)})))

(def realise-limit
  "Upper bound on how much of a result `time-execution` walks, so infinite
  seqs such as `(cycle instructions)` don't hang the runner"
  1000000)

(defn realise!
  "Forces lazy parts of x (up to `realise-limit` nodes) and returns x"
  [x]
  (dorun (take realise-limit (tree-seq coll? seq x)))
  x)

(defmacro time-execution
  "Evaluates expr, returning {:return <result> :time <elapsed description>}.
  Lazy results are realised inside the timing, so the time is charged to the
  fn that built them. Output printed by expr is left alone so debug printing
  works as expected."
  [expr]
  `(let [start# (System/nanoTime)
         ret# (realise! ~expr)]
     {:return ret#
      :time   (format "Elapsed time: %.3f msecs"
                      (/ (- (System/nanoTime) start#) 1e6))}))
