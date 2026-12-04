(ns aoc-clj-elf.api
  (:require [clojure.edn :as edn]
            [babashka.fs :as fs]
            [babashka.http-client :as http]
            [aoc-clj-elf.util :as util]))

(def default-user-agent "github.com/jjcomer/aoc-clj-elf")

(defn read-auth
  [auth-file]
  (if (fs/exists? auth-file)
    (-> auth-file str slurp edn/read-string)
    {}))

(defn- ensure-private-file!
  "Creates `f` readable by the owner only (where the OS supports it) before any
  secrets are written, so the file is never briefly readable by others"
  [f]
  (when-not (fs/windows?)
    (when-not (fs/exists? f)
      (fs/create-file f {:posix-file-permissions "rw-------"}))
    (fs/set-posix-file-permissions f "rw-------")))

(defn store-auth
  [auth-file year session-key]
  (let [auth (assoc (read-auth auth-file) year session-key)]
    (ensure-private-file! auth-file)
    (spit (str auth-file) (pr-str auth))
    (println "Stored session for" year "in" (str auth-file))))

(defn fetch-auth
  [auth-file year]
  (get (read-auth auth-file) year))

(defn user-agent
  "AoC asks automated tools to identify who is making the request. Users can add
  `:user-agent \"<repo URL> by <email>\"` to their auth file to do so."
  [auth-file]
  (if-let [ua (:user-agent (read-auth auth-file))]
    (str ua " via " default-user-agent)
    default-user-agent))

(defn fetch-error-message
  [{:keys [status]} year day]
  (case (long status)
    ;; AoC answers a missing session with 400 and an invalid/expired one with 500
    (400 500) (str "AoC rejected the session for " year " (HTTP " status "). It may have expired; "
                   "store a fresh one with `" util/*cmd* " auth :year " year " :session <SESSION>`")
    404 (str "Input for year " year " day " day " is not available yet")
    (str "Unexpected response from AoC (HTTP " status ")")))

(defn download-input
  "Downloads the input for year/day unless it is already on disk. Returns true
  if the input is available afterwards."
  [auth-file input-dir year day]
  (if-let [session (fetch-auth auth-file year)]
    (let [base-path (fs/path input-dir (str year))
          input-path (fs/path base-path (str day ".txt"))]
      (if (fs/exists? input-path)
        (do (println "Input for year" year "and day" day "has already been fetched")
            true)
        (let [url (format "https://adventofcode.com/%s/day/%s/input" year day)
              _ (println "Fetching:" url)
              response (http/get url {:headers {"Cookie" (str "session=" session)
                                                "User-Agent" (user-agent auth-file)}
                                      :throw false})]
          (if (= 200 (:status response))
            (do
              (fs/create-dirs base-path)
              (spit (str input-path) (:body response))
              (println "Input for year" year "and day" day "successfully pulled")
              true)
            (do (println (fetch-error-message response year day))
                false)))))
    (do (println (str "Missing auth for year " year ". Add it with `" util/*cmd* " auth :year " year " :session <SESSION>`"))
        false)))
