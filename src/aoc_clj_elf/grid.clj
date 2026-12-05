(ns aoc-clj-elf.grid
  "Grid visualisation for puzzle solutions."
  (:require [aoc-clj-elf.grid.frame :as frame]
            [aoc-clj-elf.grid.spec :as spec]))

(defn render
  "Returns the grid as a string, one line per row, no size limit. Uses ANSI
  colour only when `:color` or a layer `:color` is given."
  [grid opts]
  (spec/check-opts! opts)
  (let [ansi? (boolean (or (:color opts) (some :color (:layers opts))))]
    (:text (frame/text (frame/prepare grid opts) opts
                       {:max-width Long/MAX_VALUE :max-height Long/MAX_VALUE
                        :ansi? ansi?}))))
