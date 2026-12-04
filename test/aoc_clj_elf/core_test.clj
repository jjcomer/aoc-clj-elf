(ns aoc-clj-elf.core-test
  (:require [clojure.test :refer [deftest is testing]]
            [babashka.fs :as fs]
            [babashka.cli :as cli]
            [clojure.edn :as edn]
            [clojure.string :as str]
            [aoc-clj-elf.api :as api]
            [aoc-clj-elf.core :as core]
            [aoc-clj-elf.init :as init]
            [aoc-clj-elf.util :as util])
  (:import [java.time ZonedDateTime]))

(defn- at
  "A time in the AoC timezone"
  [year month day]
  (ZonedDateTime/of year month day 12 0 0 0 util/aoc-zone))

(deftest days-in-event-test
  (is (= 25 (util/days-in-event 2024)))
  (is (= 12 (util/days-in-event 2025))))

(deftest latest-event-year-test
  (is (= 2026 (util/latest-event-year (at 2026 12 4))))
  (is (= 2025 (util/latest-event-year (at 2026 11 30))))
  (is (= 2025 (util/latest-event-year (at 2026 1 2)))))

(deftest resolve-year-day-test
  (testing "defaults to today's puzzle during the event"
    (is (= {:opts {:year 2026 :day 4}} (util/resolve-year-day {} (at 2026 12 4)))))

  (testing "no default day after the event ends (12 days since 2025)"
    (is (:error (util/resolve-year-day {} (at 2026 12 13))))
    (is (:error (util/resolve-year-day {} (at 2026 12 30)))))

  (testing "no default day for a past year"
    (is (:error (util/resolve-year-day {:year 2024} (at 2026 12 4)))))

  (testing "outside December the year defaults to the last event"
    (is (= {:opts {:year 2025 :day 3}} (util/resolve-year-day {:day 3} (at 2026 7 30)))))

  (testing "explicit year and day are validated"
    (is (= {:opts {:year 2024 :day 25}} (util/resolve-year-day {:year 2024 :day 25} (at 2026 12 4))))
    (is (:error (util/resolve-year-day {:year 2025 :day 13} (at 2026 12 4))))
    (is (:error (util/resolve-year-day {:year 2014 :day 1} (at 2026 12 4))))
    (is (:error (util/resolve-year-day {:year 2027 :day 1} (at 2026 12 4))))))

(deftest time-execution-test
  (testing "lazy results are realised inside the timing"
    (let [realised (atom 0)
          {:keys [return]} (util/time-execution (map (fn [x] (swap! realised inc) x) (range 5)))]
      (is (= 5 @realised))
      (is (= [0 1 2 3 4] return))))

  (testing "infinite results don't hang"
    (is (= [1 2 1] (take 3 (:return (util/time-execution (cycle [1 2]))))))))

(deftest store-auth-test
  (fs/with-temp-dir [dir {}]
    (let [auth-file (str (fs/path dir "auth.edn"))]
      (with-out-str
        (api/store-auth auth-file 2025 "abc")
        (api/store-auth auth-file 2026 "def"))
      (is (= {2025 "abc" 2026 "def"} (api/read-auth auth-file)))
      (is (= "def" (api/fetch-auth auth-file 2026)))
      (when-not (fs/windows?)
        (is (= "rw-------" (fs/posix->str (fs/posix-file-permissions auth-file))))))))

(deftest user-agent-test
  (fs/with-temp-dir [dir {}]
    (let [auth-file (str (fs/path dir "auth.edn"))]
      (is (= api/default-user-agent (api/user-agent auth-file)))
      (spit auth-file (pr-str {:user-agent "me@example.com"}))
      (is (= (str "me@example.com via " api/default-user-agent) (api/user-agent auth-file))))))

(deftest fetch-error-message-test
  (is (re-find #"expired" (api/fetch-error-message {:status 400} 2026 1)))
  (is (re-find #"not available" (api/fetch-error-message {:status 404} 2026 1))))

(deftest version-matches-project-test
  (is (str/includes? (slurp "project.clj")
                     (str "io.github.jjcomer/aoc-clj-elf \"" init/version "\""))))

(deftest init-test
  (testing "empty directory"
    (fs/with-temp-dir [dir {}]
      (is (= ["Created bb.edn" "Created .gitignore" "Created src/"] (init/init! dir)))
      (let [bb-edn (edn/read-string (slurp (str (fs/path dir "bb.edn"))))]
        (is (= ["src"] (:paths bb-edn)))
        (is (= {:mvn/version init/version} (get-in bb-edn [:deps 'io.github.jjcomer/aoc-clj-elf])))
        (is (contains? (:tasks bb-edn) 'aoc)))
      (is (str/includes? (slurp (str (fs/path dir ".gitignore"))) "auth.edn"))
      (testing "running again changes nothing"
        (is (= ["bb.edn already uses aoc-clj-elf"] (init/init! dir))))))

  (testing "existing files are kept; missing .gitignore entries are appended"
    (fs/with-temp-dir [dir {}]
      (spit (str (fs/path dir "bb.edn")) "{:paths [\"lib\"]}")
      (spit (str (fs/path dir ".gitignore")) "target\nauth.edn")
      (fs/create-dirs (fs/path dir "src"))
      (let [results (init/init! dir)]
        (is (= 2 (count results)))
        (is (re-find #"already exists" (first results)))
        (is (= "Added AoC entries to .gitignore" (second results))))
      (is (= "{:paths [\"lib\"]}" (slurp (str (fs/path dir "bb.edn")))))
      (let [lines (str/split-lines (slurp (str (fs/path dir ".gitignore"))))]
        (is (= ["target" "auth.edn"] (take 2 lines)))
        (is (= 1 (count (filter #{"auth.edn"} lines))))
        (is (some #{"input/"} lines))))))

(deftest main-dispatch-test
  (testing "help lists every command"
    (let [out (with-out-str (core/-main "help"))]
      (doseq [[cmd] core/commands]
        (is (str/includes? out cmd)))))
  (testing "command help is passed through"
    (is (str/includes? (with-out-str (core/-main "auth" ":help")) "--session"))))

(deftest debug-input-spec-test
  (is (= {:debug true :pretty false :day 3}
         (select-keys (cli/parse-opts (util/normalize-args ["--debug" "--no-pretty" ":day" "3"]) util/debug-input-spec)
                      [:debug :pretty :day])))
  (testing "keyword and dash options can be mixed in any order"
    (is (= {:debug true :pretty false :day 3}
           (select-keys (cli/parse-opts (util/normalize-args [":day" "3" "--debug" "--no-pretty"])
                                        util/debug-input-spec)
                        [:debug :pretty :day]))))
  (is (str/includes? (util/show-help util/debug-input-spec) "--debug"))
  (is (not (str/includes? (util/show-help util/general-input-spec) "--debug"))))
