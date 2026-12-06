# Grid visualisation design

## Intent

Grid puzzles come up all the time in Advent of Code, and the bugs in them are
often visual: an off-by-one at an edge, a guard that turns the wrong way, a
flood fill that leaks through a gap. They are hard to spot in printed data and
easy to spot in a picture. Elf should let a solver draw their grid, with the
things moving over it, and step through their loop one iteration at a time,
watching the picture change in place.

## Goals

- Draw a whole grid in the terminal, with a function that maps each cell to a
  character (and optionally a colour)
- Draw large grids densely, one pixel (or a small square) per cell, so a
  140x140 or 1000x1000 grid fits on screen
- Draw **layers** over a fixed base grid: the guard, the visited set, the
  current frontier, a path. This is the common case
- Step through iterations: each call draws the new state over the old one in
  place (not a scrolling list of copies) and waits for a key before the
  solution carries on
- Work out of the box for the two common shapes (vector of rows and a sparse map
  of points to values) and let solvers plug in any other shape with two small
  functions
- Mistakes in the options give a clear message that names the problem, rather
  than a stack trace from deep inside the renderer
- **No run-time cost without `--debug`**, the same as `dbg`

## Non-goals

- Panning, zooming or scrolling around a grid bigger than the screen
  (pixel mode is the answer to big grids)
- Going back to earlier steps, or recording and replaying a run
- Exporting images or animations to files
- Hex grids, 3D grids, or graphs that aren't grids
- Grid utility functions (neighbours, parsing, directions); those may come later
  as a separate piece of work
- Terminals other than libghostty-based ones (Ghostty, and things running inside
  it such as herdr). Others may work but aren't supported

## Anti-goals

- Any measurable slowdown of a normal `solve` (without `--debug`)
- Leaving the terminal broken (raw mode on, alternate screen stuck, cursor
  hidden) after a run, including when the solution throws or the user presses
  Ctrl-C
- Changing what the solution computes: drawing never changes the values it is
  given

## Constraints

- Runs on Babashka (and should still load on the JVM, where the tests also run)
- No new dependencies. `clojure.spec.alpha` is built into Babashka (checked:
  `s/explain-str` works with no deps). Zlib and Base64 come from the JDK
  (`java.util.zip.Deflater`, `java.util.Base64`), both available in bb
- The terminal is assumed to support: 24-bit colour, the alternate screen
  buffer, synchronized output (mode 2026), and the Kitty graphics protocol
  (Ghostty 1.4+). A test image drawn with `ESC_Ga=T,f=24,...` displayed
  correctly inside herdr inside Ghostty
- Keys are read from `/dev/tty` with the terminal put into raw mode via
  `stty`, so the solution's stdin/stdout are not touched

## Approaches

| | Approach | Trade-off |
|---|---|---|
| **A (chosen)** | An **options map of functions**: `:bounds` and `:cell` describe the grid, `:char`/`:color` style it, `:layers` add things on top. Built-in defaults handle vectors of rows and point maps | Plain data and functions, easy to `def` once per puzzle and reuse; nothing to learn beyond a map. Less "formal" than a protocol |
| B | A protocol (`Grid` with `bounds` and `cell`) extended to types | Familiar for library code, but solvers would need `extend-protocol` or `reify` for a one-off shape, and a protocol can't tell two vectors of different meaning apart |
| C | Convert everything to one canonical form first (`->point-map`) and render only that | One renderer, but converting a 1000x1000 grid on every step is slow, and layers still need a separate path |

Chosen with the user: **A**. The user also asked for clojure.spec so mistakes
in the options are reported well.

## Design

### Namespace and entry points

New namespace `aoc-clj-elf.grid`, required in the solution template as
`[aoc-clj-elf.grid :as grid]`.

- `(grid/show grid opts)`: **macro**, the main entry point. Draws the grid with
  its layers, then waits for a key. Returns `grid` unchanged, so it can sit in a
  `->` pipeline or at the end of a loop body like `dbg`
  - Without `--debug` it expands to just `grid` (decided when the file loads,
    exactly like `dbg`, reading the same `debug/settings` `:enabled?` flag)
  - In a REPL it is on by default, like `dbg`, but prints frames as plain text
    instead of stepping (see "Outside the runner" below)
- `(grid/render grid opts)`: plain **function**, returns the character-mode
  picture as a string (no colour codes when `:color` is not given). Always
  available, never elided. Useful in tests, in a REPL, or to `println` a final
  state

### Coordinates

- Points are `[x y]`: x is the column, y is the row, both counting from the
  top-left. For a vector of rows that means `(get-in grid [y x])`
- `:coords :row-col` switches to `[row col]` points for solvers who think that
  way. It applies to `:cell`, `:bounds` and every layer

### Describing the grid: `:bounds` and `:cell`

These are the "basic functions" a solver supplies for a shape elf doesn't know:

- `:bounds (fn [g] [min-x min-y max-x max-y])`: inclusive bounds
- `:cell (fn [g p] value)`: the value at point `p`, or `nil` for nothing there

Defaults, chosen by looking at the grid:

| Grid | `:bounds` | `:cell` |
|---|---|---|
| Vector of vectors | `[0 0 (dec widest-row) (dec rows)]` | `(get-in g [y x])` |
| Vector (or seq) of strings, e.g. `(str/split-lines input)` | same | the character at `x` in row `y` |
| Map whose keys are points | min/max over the keys | `(get g p)` |
| A set of points | min/max over the points | `true` if present |

Anything else without `:bounds`/`:cell` is a spec error that says which keys are
needed.

### Styling: `:char` and `:color`

- `:char (fn [v] char-or-string)`: what to draw for a cell value. Default:
  characters as themselves, `nil` as a space, `true` as `#`, `false` as `.`,
  single-digit numbers as the digit, anything else as the first character of
  its `str`
- `:color (fn [v] colour)` (optional): the foreground colour. A colour is a
  keyword from a small named set (`:red :green :yellow :blue :magenta :cyan
  :white :grey :black :orange`) or `[r g b]`. `nil` means the default colour

### Layers

`:layers` is a vector of layers drawn over the base grid in order, so later
layers win. A layer is a map:

- `:points`: a collection of points (set, vector, seq) **or** a map of point to
  value
- `:char`: a character, or a function of the value (for point maps)
- `:color`: a colour, or a function of the value
- `:label` (optional): shown in the status line legend, e.g. `"guard"`

Points in a layer that fall outside the grid's bounds are still drawn: the
drawing area grows to include them and the area outside the grid is shaded, so
an off-by-one that walks off the edge is visible rather than silently clipped.
(My call, from the motivation. Growth is capped at the screen size.)

Layers are usually built inline from the loop's state:

```clojure
(grid/show grid (assoc guard-opts
                       :layers [{:points visited :char \X :color :grey}
                                {:points #{pos} :char \^ :color :red :label "guard"}]
                       :info {:step i :dir dir}))
```

### Border (added after review, approved by the user)

- `:border` (boolean) draws a box around the grid's real edge so it is easy to
  see where the grid ends. It **defaults to on for `show`** and off for
  `render` (so `render` output stays plain for tests); `:border false` turns it
  off in `show`, `:border true` turns it on in `render`
- Character mode: `┌─┐│└┘` in a dim colour (plain `+-|` style box characters
  are not used; the Unicode box is fine in Ghostty). Pixel mode: a 1-cell frame
  in a distinct colour
- The border sits between the grid and the shaded outside area, taking one
  row/column on each side: layer points outside the grid are drawn beyond the
  border, so a point one step past the right edge appears just right of the
  line
- The border counts toward fitting the screen and is clipped like the rest of
  the frame
- An empty grid (no grid bounds, only layer points) has no border

### Two modes

- **Character mode** (default, `:mode :chars`): one terminal cell per grid cell,
  coloured with 24-bit ANSI colour. If the grid is larger than the terminal it
  is cut off at the edge and the status line says so (and suggests
  `:mode :pixels`)
- **Pixel mode** (`:mode :pixels`): the grid is drawn as an image with the Kitty
  graphics protocol (raw RGB, base64, zlib-compressed), one image pixel per
  cell, scaled up by the terminal to fill the available space while keeping
  square cells. Colours come from `:color` (base grid) and each layer's
  `:color`; `:char` is ignored. Without a `:color`, a default palette is used:
  `nil` black, `\.` and `false` dark grey, `\#` and `true` white, other values
  get a stable colour per distinct value
- The image is sent with a fixed image id so each step replaces the last one
  instead of piling up

### Stepping

- The first `grid/show` in a run switches to the **alternate screen** and hides
  the cursor. Each call draws the frame from the top-left, wrapped in
  synchronized output so the frame appears all at once without flicker
- Under the picture, a **status line**: the step number (count of `show` calls
  so far), the `:info` value printed on one line (if given), the layer legend,
  and the keys
- Then it waits for a key:
  - **space** or **enter**: next step
  - **c**: continue without waiting; frames keep drawing as fast as the
    solution produces them. `:delay-ms` in the options (default 0) slows this
    down so it can be watched. Pressing any key while continuing goes back to
    stepping
  - **q**: stop showing; later `show` calls in this run do nothing (one atom
    check) and the solution runs to the end
- When the part finishes (or throws), elf leaves the alternate screen, restores
  the cursor and the terminal mode, and prints one line to the normal screen:
  how many steps were shown. A shutdown hook also restores the terminal on
  Ctrl-C
- `solve` and `test` both support this (`bb aoc test --debug` steps through the
  example, which is usually the most useful place)
- Ctrl-C still stops the run: raw mode is set so the terminal still turns
  Ctrl-C into an interrupt (`-icanon -echo`, not full `raw`)

### Other output while a grid is on screen

Chosen with the user: **capture it**.

- While the alternate screen is up, `*out*` and `*err*` are rebound to a buffer,
  so `dbg`, `println` and the solution's own printing don't draw over the frame
- Frames themselves are written to the real terminal output, not the buffer
- The last few lines of captured output (as many as fit below the status line,
  at most 10) are shown under the status line on each frame
- When elf leaves the alternate screen, everything captured is printed to the
  normal screen in order, followed by the "N steps shown" line, so nothing is
  lost

### Outside the runner

Chosen with the user: stepping in place **only happens under
`bb aoc solve --debug` and `bb aoc test --debug`**. The runner turns it on for
the run. Everywhere else (a REPL, or the runner with output piped or no
terminal to read keys from), `show` prints each frame as plain character-mode
text to `*out*`, one after the other, without waiting. This avoids a REPL
session drawing into, and waiting for keys in, a terminal the user isn't
looking at. `grid/render` covers quick looks in a REPL.

### Option checking with spec

- Specs (`s/def`) for the options map, layers, colours and modes, in
  `aoc-clj-elf.grid`
- When `grid/show` is enabled and its options are a literal map whose values
  are all constants (no code to evaluate), they are checked when the file loads, so a typo fails before the solution starts, with
  the file and line
- Otherwise (the usual case: options `def`'d and `assoc`ed), they are checked on
  each call before drawing. This only happens with `--debug`, so it costs
  nothing in a normal run
- A failure throws `ex-info` with a short message built from
  `s/explain-data`: which key, what was wrong, what was expected (e.g.
  `:color must be a colour keyword like :red or [r g b], got "red"`). Elf
  restores the terminal before the error is printed
- Unknown keys in the options are reported (likely typos such as `:colour`)

### Runner changes

- The runner enables stepping in place for the run when it has a terminal
  (stdout is a terminal and `/dev/tty` can be opened)
- `solve`: after each part (in a `finally`), the runner calls a grid function
  that leaves the alternate screen, restores the terminal, and prints the
  captured output and the step count, if a `show` call entered the alternate
  screen. The step counter and "stopped" (`q`) state reset at the start of each
  part
- `test`: the same restore happens after each test that used `show`, and also
  just before clojure.test prints a failure or error report, so reports land on
  the normal screen. The step count line comes once per test. (My call.)

### Template and docs

- `resources/solution.template` adds `[aoc-clj-elf.grid :as grid]`
- README: a "Grids" section with a vector-of-rows example, a point-map example,
  a layers-in-a-loop example, pixel mode, the keys, the terminal requirement,
  and that it needs `--debug`
- Changelog entry for the release

## Phasing

The pieces can land in one release, but are built in this order so each step is
usable on its own:

1. `render` (character mode, defaults, layers, specs)
2. `show` with stepping in character mode, terminal setup and restore, runner
   hook, fallback without a tty
3. Pixel mode

## Calls I made (not discussed with the user)

- Points outside the grid grow the drawing area, shaded, so off-by-ones show
- `:coords :row-col` also flips `:bounds` to `[min-row min-col max-row max-col]`
- In pixel mode a layer without `:color` gets a colour from the default palette
  by its position in `:layers`
- Restore-per-test behaviour under `test --debug` (above)

## Left to the builder

- The exact default palette and how "stable colour per value" is computed
- How the terminal size is found (`stty size`, or asking the terminal) and how
  the Kitty image is sized to it (`c`/`r` parameters)
- How the spec messages are worded, beyond naming the key, the problem and what
  was expected
- Internal structure of the namespace (it may be split into a few namespaces)
- Test strategy: `render` is plain and easy to test; the terminal parts may need
  a manual check in Ghostty
