# Grid Visualisation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add `aoc-clj-elf.grid`: `render` (grid to text) and a `show` macro that steps through a solution's loop, redrawing a grid with layers in place in the terminal (characters or Kitty-protocol pixels), elided entirely without `--debug`.

**Architecture:** A pure pipeline (shape defaults → spec check → `prepare` a frame → draw as text or RGB pixels) under a thin stateful layer (a session atom plus a terminal map of functions) that the runner opens and closes around each part/test. The terminal map is injectable, so the stepping logic is tested with a fake terminal; only real-tty behaviour needs a manual check in Ghostty.

**Tech Stack:** Babashka (JDK 25 under bb), JVM Clojure 1.12 for `lein test`, clojure.spec.alpha, java.util.zip.Deflater, java.util.Base64, bling (existing).

**Spec:** `docs/superpowers/specs/2026-12-04-grid-visualization-design.md`

## Global Constraints

- No new dependencies (spec, Deflater, Base64 are built in)
- Without `--debug`, `(grid/show g opts)` expands to just `g` — decided at load time from `(:enabled? @aoc-clj-elf.debug/settings)`, the same flag `dbg` uses
- Points are `[x y]` (x = column, from top-left); `:coords :row-col` flips points, `:cell` and `:bounds` to `[row col]` / `[min-row min-col max-row max-col]`
- Named colours: `:red :green :yellow :blue :magenta :cyan :white :grey :black :orange`, or `[r g b]` (0–255)
- Keys: space/enter = next, `c` = continue (any key returns to stepping), `q` = stop showing for the rest of the part
- Stepping in place only under `bb aoc solve --debug` / `bb aoc test --debug` with a terminal; everywhere else `show` prints plain frames to `*out*` without waiting
- While the alternate screen is up, `*out*`/`*err*` are captured; last ≤10 lines shown under the status line; all printed to the normal screen on exit, then `Grid: N steps shown`
- The terminal is always restored (alt screen left, cursor shown, stty restored) on normal exit, exception, and Ctrl-C
- Every code file must load and its tests pass on both `bb test` and `lein test` (JVM: `JAVA_HOME=~/.local/share/mise/installs/java/corretto-21/Contents/Home lein -o test`)
- Release version `0.5.0` (project.clj and `aoc-clj-elf.init/version`, kept in sync by an existing test)

## Review Focus

1. Grids shaped like AoC state, e.g. a visited set of `[[x y] dir]` — must give a clear spec error naming the point shape, not a ClassCastException (test in Task 2)
2. Empty and ragged grids (`[]`, `{}`, rows of different lengths) — render without throwing; missing cells are blank (test in Task 1/3)
3. A layer point far outside the grid (e.g. `[100000 0]`) — must not allocate a huge frame (test in Task 3)
4. A solution throwing mid-stepping — terminal restored and captured output still printed (test in Task 5)
5. A long or multi-line `:info` value — status line stays one line, cut to the width (test in Task 5)

---

## File Structure

| File | Responsibility |
|---|---|
| `src/aoc_clj_elf/grid/shape.clj` | Default `:bounds`/`:cell` per grid shape, `:row-col` flipping |
| `src/aoc_clj_elf/grid/spec.clj` | Specs for options; `check-opts!` with friendly messages; `constant-form?` |
| `src/aoc_clj_elf/grid/frame.clj` | `prepare` (bounds union + capping, base values, layer overlay), default chars, colour names → RGB, text drawing |
| `src/aoc_clj_elf/grid/pixels.clj` | Palette, RGB byte array, Kitty escape string |
| `src/aoc_clj_elf/grid/term.clj` | Escapes, tty detection, stty raw mode, key reading, switching writer, the real terminal map |
| `src/aoc_clj_elf/grid.clj` | Public API: `render`, `show` macro, session (`with-session`, `end-session!`) |
| `test/aoc_clj_elf/grid_test.clj` and `test/aoc_clj_elf/grid/*_test.clj` | Tests per namespace |
| `dev/grid_demo.clj` + `grid-demo` bb task | Manual check in a real terminal |

---

### Task 1: Grid shapes

**Files:**
- Create: `src/aoc_clj_elf/grid/shape.clj`
- Test: `test/aoc_clj_elf/grid/shape_test.clj`
- Modify: `bb.edn` (add the new test namespaces to the `test` task — do this in each task as namespaces appear)

**Interfaces:**
- Produces: `(shape/accessors grid opts) -> {:bounds [min-x min-y max-x max-y] :cell (fn [[x y]] value)}` — always in internal `[x y]` form; `:bounds` is `nil` for an empty grid. Uses `(:bounds opts)`/`(:cell opts)` when given (calling them with the user's point convention), otherwise the defaults below. Throws `ex-info` with `{:type :aoc-clj-elf.grid/unknown-shape}` and message `grid/show doesn't know how to read a <class name>. Pass :bounds and :cell in the options.` for anything else.
- Produces: `(shape/flip p)` — `[a b] -> [b a]`.

Defaults (from the spec): vector of vectors and vector/seq of strings → `[0 0 (dec widest-row) (dec rows)]`, cell `(get-in g [y x])` / char at x of row y (nil past the row end); map with point keys → min/max over keys, `(get g p)`; set of points → min/max, `true` if present. With `:coords :row-col`, user fns get and return row-col forms; the vector default under row-col is the same grid read the same way (only the point order at the user boundary changes).

- [ ] **Step 1: Write failing tests** — `vector-of-vectors`, `strings`, `point-map`, `point-set`, `ragged-rows` (`["ab" "abcd"]`: bounds `[0 0 3 1]`, cell `[3 0]` is nil), `empty-grids` (`[]`, `{}`, `#{}` → `:bounds nil`), `custom-fns` (`{:bounds (fn [_] [0 0 1 1]) :cell (fn [_ p] p)}` → cell `[1 0]` is `[1 0]`), `row-col` (`{:coords :row-col :bounds (fn [_] [0 0 2 5])}` → internal bounds `[0 0 5 2]`; user `:cell` receives `[y x]`), `unknown-shape` (a string `"abc"` → ex-info with the message above, containing `java.lang.String`).
- [ ] **Step 2: Run** `bb test` — Expected: FAIL, namespace not found
- [ ] **Step 3: Implement `accessors` and `flip`**
- [ ] **Step 4: Run** `bb test` — Expected: all pass
- [ ] **Step 5: Commit** `Add grid shape defaults`

### Task 2: Option specs

**Files:**
- Create: `src/aoc_clj_elf/grid/spec.clj`
- Test: `test/aoc_clj_elf/grid/spec_test.clj`

**Interfaces:**
- Produces: `(spec/check-opts! opts) -> opts` or throws `ex-info` with `{:type :aoc-clj-elf.grid/invalid-opts :problems [...]}` and a message starting `Invalid grid options:` followed by one line per problem: the key path, what was wrong, the bad value (`pr-str`), what was expected.
- Produces: `(spec/constant-form? form) -> boolean` — true for literals only: keywords, numbers, strings, chars, booleans, nil, and vectors/maps/sets of those. Symbols and lists are not constant.
- Produces: `spec/colour-names` — the set of named colours from Global Constraints.

Keys and their specs: `:bounds` fn; `:cell` fn; `:char` fn; `:color` fn; `:coords` `#{:xy :row-col}`; `:mode` `#{:chars :pixels}`; `:info` any; `:delay-ms` nat-int; `:layers` vector of layer. Layer keys: `:points` (coll of points, or map of point → any); `:char` char, string, or fn; `:color` colour or fn; `:label` string. Point: vector of two ints. Colour: named keyword or `[r g b]` ints 0–255. Unknown keys in opts or in a layer are problems ("unknown key").

- [ ] **Step 1: Write failing tests** — `valid-opts-pass` (full example from the spec's layers section returns opts), `bad-color-message` (`{:layers [{:points #{} :color "red"}]}` → message contains `:layers 0 :color`, `"red"`, `:red`), `unknown-key` (`{:colour :red}` → message contains `:colour` and `unknown key`), `bad-mode` (`{:mode :pixel}` → mentions `:chars` and `:pixels`), `state-shaped-points` (`{:layers [{:points #{[[1 2] :up]}}]}` → message contains `[[1 2] :up]` and `[x y]`), `constant-form` (`{:mode :pixels :layers [{:points #{[1 2]} :color [1 2 3]}]}` true; `{:char my-fn}` false; `{:info (inc i)}` false).
- [ ] **Step 2: Run** `bb test` — Expected: FAIL
- [ ] **Step 3: Implement** with `s/def`, `s/keys` plus a closed-key check, and `s/explain-data` turned into messages. Check each layer's points in full (debug-only cost is accepted).
- [ ] **Step 4: Run** `bb test` — Expected: pass
- [ ] **Step 5: Commit** `Add grid option specs`

### Task 3: Frames and `render`

**Files:**
- Create: `src/aoc_clj_elf/grid/frame.clj`, `src/aoc_clj_elf/grid.clj` (with `render` only for now)
- Test: `test/aoc_clj_elf/grid/frame_test.clj`, `test/aoc_clj_elf/grid_test.clj`

**Interfaces:**
- Consumes: `shape/accessors`, `shape/flip`, `spec/check-opts!`
- Produces: `(frame/prepare grid opts) -> {:bounds [x0 y0 x1 y1] :grid-bounds [..] :value (fn [p]) :overlay {p {:char c :color col :layer i}} :dropped n}` — `:bounds` is the grid bounds grown to include layer points, but by at most `frame/max-margin` (= 10) cells on each side; points further out are not drawn and counted in `:dropped`. Empty grid with no layer points → `:bounds nil`.
- Produces: `(frame/default-char v) -> char` per spec (char as itself, nil → space, true → `#`, false → `.`, 0–9 → digit, else first char of `str`, empty str → space). Layer without `:char`: `default-char` of the value for point maps, `\*` for collections.
- Produces: `(frame/rgb colour) -> [r g b]` for named colours and vectors.
- Produces: `(frame/text prepared opts {:max-width w :max-height h :ansi? bool}) -> {:text s :clipped? bool}` — one line per row, joined with `\n`, cut to w×h from the top-left of `:bounds`. Outside-grid cells: with `:ansi?` a dark background `[40 40 40]` (and the layer char or space); without, `░`. Colours: 24-bit fg codes (`\e[38;2;r;g;bm`), reset at the end of each line.
- Produces: `(grid/render grid opts) -> string` — checks opts, prepares, and returns `:text` with `:ansi?` true only if `(:color opts)` or any layer has `:color`; no size limit.

- [ ] **Step 1: Write failing tests** — `render-strings` (`(render ["#." ".#"] {})` = `"#.\n.#"`), `render-booleans` (`[[true false]]` → `"#."`), `layer-wins` (two layers on the same point, the later's char shows), `point-map-layer-char-fn` (`{:points {[0 0] 3} :char (fn [v] (char (+ 48 v)))}` → `3`), `outside-shading-plain` (`(render ["."] {:layers [{:points #{[2 0]} :char \G}]})` = `".░G"`), `far-point-capped` (point `[100000 0]` on a 1×1 grid: `prepare` `:bounds` is `[0 0 0 0]` and `:dropped` 1; runs fast), `row-col` (`(render [".." ".."] {:coords :row-col :layers [{:points #{[1 0]} :char \X}]})` = `"..\nX."`), `ansi-colour` (`(render ["a"] {:color (constantly :red)})` contains `\u001b[38;2;`), `clip` (`frame/text` of a 5×5 grid with max 3×2 → 2 lines of 3, `:clipped? true`), `empty` (`(render [] {})` = `""`), `ragged` (`(render ["ab" "abcd"] {})` = `"ab  \nabcd"`).
- [ ] **Step 2: Run** `bb test` — Expected: FAIL
- [ ] **Step 3: Implement** `frame` and `grid/render`
- [ ] **Step 4: Run** `bb test` — Expected: pass
- [ ] **Step 5: Commit** `Add grid render`

### Task 4: Terminal primitives

**Files:**
- Create: `src/aoc_clj_elf/grid/term.clj`
- Test: `test/aoc_clj_elf/grid/term_test.clj`

**Interfaces:**
- Produces escape constants: `enter-alt` = `"\e[?1049h\e[?25l"`, `leave-alt` = `"\e[?25h\e[?1049l"`, `sync-start` = `"\e[?2026h"`, `sync-end` = `"\e[?2026l"`, `home` = `"\e[H"`, `clear-below` = `"\e[J"`.
- Produces: `(term/switch-writer real target)` — a `java.io.Writer` (`proxy`; checked to work in bb) that writes to `real` when `@target` is nil, otherwise to the `StringWriter` in `@target`. `flush` flushes `real`.
- Produces: `(term/available?) -> boolean` — true when `(System/console)` is non-nil and `.isTerminal`, and `/dev/tty` opens for reading. Must return false (not throw) when there is no tty.
- Produces: `(term/open) -> term`, the real terminal map:
  `{:write (fn [s]) :read-key (fn [] char) :key-ready? (fn [] bool) :size (fn [] [cols rows]) :enter! (fn []) :leave! (fn [])}`. `:write` writes and flushes to `/dev/tty`. `:enter!` saves `stty -g`, sets `stty -icanon -echo min 1` (not `raw`, so Ctrl-C still interrupts), writes `enter-alt`, and registers (once) a shutdown hook that calls `:leave!`. `:leave!` is idempotent: writes `leave-alt`, restores the saved stty. stty runs via `ProcessBuilder` with input redirected from `/dev/tty`. `:size` from `stty size`.

- [ ] **Step 1: Write failing tests** — `escapes` (exact strings above), `switch-writer-routes` (prints before/after go to `real`; while `target` holds a StringWriter, `println` and `prn` go to it), `available-is-false-without-tty` (in the test run, where there's no tty, returns false without throwing — guard with `(when-not (System/console) ...)` so it is skipped when run in a terminal).
- [ ] **Step 2: Run** `bb test` — Expected: FAIL
- [ ] **Step 3: Implement** `term`
- [ ] **Step 4: Run** `bb test` and the JVM `lein test` — Expected: pass on both (proxy of `java.io.Writer` must work on both)
- [ ] **Step 5: Commit** `Add terminal primitives for grid`

### Task 5: Session and `show`

**Files:**
- Modify: `src/aoc_clj_elf/grid.clj`
- Test: `test/aoc_clj_elf/grid_test.clj`

**Interfaces:**
- Consumes: `term/*` from Task 4, `frame/*`, `spec/*`
- Produces: `session` atom `{:term nil :active? false :step 0 :stopped? false :continuing? false :captured nil}`
- Produces: `(grid/with-session {:term t} & body)` macro — sets `:term` (nil = plain mode), binds `*out*`/`*err*` to switch writers over the current ones sharing one capture target, runs body, and in `finally` calls `end-session!` then clears `:term`.
- Produces: `(grid/end-session!)` — if `:active?`: calls the term's `:leave!`, switches capture off, prints captured text (if any) then `Grid: N steps shown` to the real out. Always resets `:step`, `:stopped?`, `:continuing?`, `:active?`, `:captured`. Safe to call any time.
- Produces: `(grid/show* grid opts)` — the runtime: returns nil; does nothing if `:stopped?`; increments `:step`; `check-opts!`; then plain or interactive drawing.
- Produces: `(grid/show grid opts)` macro — when disabled at expansion, returns `grid` form; when enabled, if `(spec/constant-form? opts)` runs `check-opts!` at expansion (throwing with file:line in the message); expands to `(let [g# ~grid] (show* g# ~opts) g#)`.

Behaviour:
- **Plain** (no term): print the frame text (`:ansi?` as `render`, no size limit) then the status line, to `*out*`; no waiting.
- **Interactive**: first call: `:enter!`, mark `:active?`, set capture target to a new StringWriter. Each frame is written with one `:write`: `sync-start home <frame> clear-below <status> <captured tail> sync-end`, with frame sized to `(:size term)` minus the status and output lines; captured tail = the last `min 10 n` non-empty lines that fit. Then: if `:continuing?`, sleep `:delay-ms` and if `:key-ready?` read the key and leave continuing; otherwise block on `:read-key` — space/enter/other: next; `c`: set continuing; `q`: set stopped.
- **Status line**: `step N`, then ` · ` + `:info` as `pr-str` with newlines replaced by spaces (if given), then ` · ` + each layer label as `<char> <label>`, then (interactive only) `  [space] next  [c] continue  [q] stop showing`; when clipped, append `  (clipped: try :mode :pixels)`; when `:dropped` > 0, `  (N points off screen)`. Cut to the terminal width (80 in plain mode).

- [ ] **Step 1: Write failing tests** (with a fake term: `:write` appends to an atom, `:read-key` pops from a queue of chars, `:key-ready?` false, `:size` `[40 12]`, `:enter!`/`:leave!` record calls):
  - `disabled-show-is-bare-form` — with `:enabled? false`, `(macroexpand-1 '(aoc-clj-elf.grid/show g {}))` = `'g`
  - `show-returns-grid` — plain mode, `(show ["#"] {})` returns `["#"]` and prints `#` and `step 1`
  - `plain-mode-doesnt-wait` — plain mode, three calls print `step 1`..`step 3`
  - `interactive-steps-and-redraws` — keys `[\space \space]`, two calls: `:enter!` once, each write starts with `sync-start` and contains `home`, the second contains `step 2`
  - `q-stops-showing` — keys `[\q]`, three calls: one write; after `end-session!`, a new call draws again with `step 1`
  - `continue-mode` — keys `[\c]`, three calls: three writes, `:read-key` called once
  - `capture-and-replay` — in `with-session` with the fake term, `(show ...)`, `(println "hello")`, `(show ...)`: the second frame write contains `hello`; after the body, real out contains `hello` then `Grid: 2 steps shown`
  - `exception-restores` — body throws after a `show`: `:leave!` called, captured output printed, exception propagates
  - `long-info-one-line` — `:info` a 500-char string containing `\n`: status line has no newline and is ≤ 40 chars
  - `literal-opts-checked-at-load` — `(macroexpand-1 '(aoc-clj-elf.grid/show g {:mode :pixel}))` with enabled settings throws with `Invalid grid options`
- [ ] **Step 2: Run** `bb test` — Expected: FAIL
- [ ] **Step 3: Implement** the session, `show*`, `show`, `with-session`, `end-session!`
- [ ] **Step 4: Run** `bb test` and JVM `lein test` — Expected: pass
- [ ] **Step 5: Commit** `Add grid show with stepping`

### Task 6: Runner integration and template

**Files:**
- Modify: `src/aoc_clj_elf/runner.clj`, `resources/solution.template`
- Test: `test/aoc_clj_elf/grid_test.clj` (runner-facing tests), plus existing tests

**Interfaces:**
- Consumes: `grid/with-session`, `grid/end-session!`, `term/available?`, `term/open`
- Produces: `(runner/grid-term debug-opts) -> term or nil` — `(when (and (:debug debug-opts) (term/available?)) (term/open))`
- Produces: `(runner/grid-report-hook report) -> fn` — wraps a clojure.test `report` fn: for `:fail` and `:error` calls `grid/end-session!` before delegating; for `:end-test-var` delegates then calls `grid/end-session!`.

Changes: `run-solution` runs everything after loading inside `(grid/with-session {:term (grid-term debug-opts)} ...)`, with each of generator, part 1 and part 2 followed by `(grid/end-session!)` in a `finally` before its result callout is printed. `run-tests` runs `test/run-tests` inside `with-session` with `test/report` bound to `(grid-report-hook test/report)`. Template ns requires gain `[aoc-clj-elf.grid :as grid]`.

- [ ] **Step 1: Write failing tests** — `report-hook-ends-session-before-failure` (fake active session; calling the hooked report with `{:type :fail}` calls the fake term's `:leave!` before the original report fn runs — record order in an atom), `report-hook-ends-after-test-var`, `template-requires-grid` (template text contains `[aoc-clj-elf.grid :as grid]`), `grid-term-off-without-debug` (`(grid-term {})` is nil).
- [ ] **Step 2: Run** `bb test` — Expected: FAIL
- [ ] **Step 3: Implement** the runner changes and template line
- [ ] **Step 4: Run** `bb test` and JVM `lein test` — Expected: pass. Also verify that binding `clojure.test/report` takes effect in bb by checking `report-hook` is actually called during a `run-tests` on a tiny namespace with one failing test (assert in a test).
- [ ] **Step 5: Commit** `Run solutions and tests inside a grid session`

### Task 7: Pixel mode

**Files:**
- Create: `src/aoc_clj_elf/grid/pixels.clj`
- Modify: `src/aoc_clj_elf/grid.clj` (draw `:mode :pixels`)
- Test: `test/aoc_clj_elf/grid/pixels_test.clj`

**Interfaces:**
- Consumes: `frame/prepare`, `frame/rgb`
- Produces: `(pixels/colour-of v) -> [r g b]` default palette: nil `[0 0 0]`, `\.`/false `[40 40 40]`, `\#`/true `[255 255 255]`, else `(nth palette (mod (hash v) (count palette)))` over a fixed 12-colour palette (builder picks the colours; distinct from the above). Outside-grid cells `[20 20 50]`. Layer without `:color`: `(nth palette layer-index)`.
- Produces: `(pixels/rgb-bytes prepared opts) -> {:bytes byte-array :width w :height h}` — row-major RGB, w×h×3, one pixel per cell over `:bounds`; base colour from `(:color opts)` else `colour-of`; overlay colours win.
- Produces: `(pixels/kitty image {:cols c :rows r}) -> string` — delete `\e_Ga=d,d=I,i=1,q=2\e\\`, then the zlib-deflated, base64 data in chunks of ≤4096 chars: first `\e_Ga=T,f=24,o=z,s=<w>,v=<h>,i=1,q=2,c=<c>,r=<r>,m=<0|1>;<chunk>\e\\`, following `\e_Gm=<0|1>;<chunk>\e\\`, last has `m=0`.

`show` in pixel mode (interactive): the frame part of the write is `home` + the Kitty string sized so cells stay square within the available area (builder decides how, per the spec), followed by the status lines placed below it. Plain mode with `:mode :pixels` prints the text frame instead (pixels need a terminal).

- [ ] **Step 1: Write failing tests** — `bytes-layout` (`["#." ".#"]` → 12 bytes, first pixel white, second `[40 40 40]`), `overlay-colour` (layer `:color :red` at `[1 0]` → bytes 3–5 equal `(frame/rgb :red)`), `kitty-roundtrip` (decode: strip escapes, join chunks, base64-decode, inflate → equals the input bytes; header contains `f=24`, `o=z`, `s=2`, `v=2`, `i=1`), `kitty-chunks` (a 200×200 random image yields several chunks, every chunk ≤ 4096 chars, only the last has `m=0`), `plain-pixels-falls-back-to-text` (plain mode `(show ["#"] {:mode :pixels})` prints `#`).
- [ ] **Step 2: Run** `bb test` — Expected: FAIL
- [ ] **Step 3: Implement** `pixels` and the pixel branch in `show*`
- [ ] **Step 4: Run** `bb test` and JVM `lein test` — Expected: pass
- [ ] **Step 5: Commit** `Add pixel mode for grid show`

### Task 8: Demo, docs and version

**Files:**
- Create: `dev/grid_demo.clj` (a guard walk on a small built-in map plus a 200×200 pixel-mode loop), `grid-demo` task in `bb.edn` that runs it inside `grid/with-session` with `(term/open)` when `(term/available?)`, with debug enabled
- Modify: `README.md` (new "Grids" section after "Debugging": vector-of-rows example, point map, layers in a loop, pixel mode, keys, output capture, needs `--debug`, plain text in a REPL, Ghostty requirement, `grid/render`; template note for solutions created before 0.5.0), `project.clj` and `src/aoc_clj_elf/init.clj` → `0.5.0`, Changelog `### 0.5.0`

- [ ] **Step 1: Bump the version** in `project.clj` only; run `bb test` — Expected: FAIL on the version-sync test
- [ ] **Step 2: Bump `init/version`**, run `bb test` — Expected: pass
- [ ] **Step 3: Write the demo and README/Changelog**; run `bb grid-demo < /dev/null` without a tty — Expected: plain frames printed, exits 0
- [ ] **Step 4: Run** `bb test` and JVM `lein test` — Expected: pass
- [ ] **Step 5: Commit** `Grid docs, demo and 0.5.0`
- [ ] **Step 6: Manual check (the user, in Ghostty/herdr):** `bb grid-demo` — char frames redraw in place, space/c/q work, `dbg` output appears under the status line and after exit, pixel frames replace each other, Ctrl-C leaves a working terminal
