(ns aoc-clj-elf.init
  "Sets up a new Advent of Code project in the current directory"
  (:require [babashka.fs :as fs]
            [clojure.string :as str]))

(def version
  "This library's version. Keep in sync with project.clj (a test checks this)."
  "0.3.0")

(def aoc-task
  "The single bb task a project needs"
  (str "{aoc {:doc \"Advent of Code helper. Try: bb aoc help\"\n"
       "       :requires ([aoc-clj-elf.core :as aoc])\n"
       "       :task (apply aoc/-main *command-line-args*)}}"))

(defn bb-edn
  []
  (str "{:paths [\"src\"]\n"
       " :deps {io.github.jjcomer/aoc-clj-elf {:mvn/version \"" version "\"}}\n"
       " :tasks " (str/replace aoc-task "\n" "\n        ") "}\n"))

(def gitignore-entries
  [["# Your AoC session token" "auth.edn"]
   ["# AoC asks that puzzle inputs not be shared publicly" "input/"]
   ["# Tooling caches" ".cpcache/" ".nrepl-port"]])

(defn- missing-gitignore-lines
  "The entries from `gitignore-entries` not already in `existing`, with their comments"
  [existing]
  (let [present (set (map str/trim (str/split-lines existing)))]
    (for [[comment & entries] gitignore-entries
          :let [missing (remove present entries)]
          :when (seq missing)
          line (cons comment missing)]
      line)))

(defn init!
  "Creates bb.edn, .gitignore and src/ in `dir`, leaving existing files alone
  (missing .gitignore entries are appended). Returns a list of what was done."
  [dir]
  (let [bb-edn-file (fs/path dir "bb.edn")
        gitignore-file (fs/path dir ".gitignore")
        src-dir (fs/path dir "src")]
    (remove nil?
            [(cond
               (and (fs/exists? bb-edn-file)
                    (str/includes? (slurp (str bb-edn-file)) "aoc-clj-elf.core"))
               "bb.edn already uses aoc-clj-elf"

               (fs/exists? bb-edn-file)
               (str "bb.edn already exists, so it was left alone. Add this task to its :tasks map:\n\n"
                    aoc-task
                    "\n\nand io.github.jjcomer/aoc-clj-elf {:mvn/version \"" version "\"} to its :deps")
               :else
               (do (spit (str bb-edn-file) (bb-edn))
                   "Created bb.edn"))
             (let [existing (if (fs/exists? gitignore-file) (slurp (str gitignore-file)) "")
                   missing (missing-gitignore-lines existing)]
               (when (seq missing)
                 (spit (str gitignore-file)
                       (str existing
                            (when-not (or (str/blank? existing) (str/ends-with? existing "\n")) "\n")
                            (when-not (str/blank? existing) "\n")
                            (str/join "\n" missing) "\n"))
                 (if (str/blank? existing) "Created .gitignore" "Added AoC entries to .gitignore")))
             (when-not (fs/exists? src-dir)
               (fs/create-dirs src-dir)
               "Created src/")])))
