# Generation-only two-timeline regression

`src/TwoTimelines.lf` and `expected/TwoTimelines.maude` are compared by
`MaudeRegressionTest.twoTimelineModelMatchesGoldenFile`. They cover shared
positive execution defaults, two processors, inherited reaction timing, an
explicit zero-duration override, a logical action, and a translated deadline
handler. All three analysis commands have explicit finite nanosecond bounds.

This directory is deliberately outside the executable legacy golden suite.
The deferred backend wrapper-preservation fix is needed before positive-duration
bounded execution can be an acceptance test. A generation pass does not establish
the behavioral claims in the fixture comments.

After that fix, add executable assertions that reachability finds `result = 2`,
LTL returns true, and timed simulation completes with the handler effect. Also
check physical time 2 and the zero override's lack of additional elapsed time.
Pin the compatible backend revision when enabling those tests. Do not weaken
them to accept `No solution` or an unchanged initial simulation state.
