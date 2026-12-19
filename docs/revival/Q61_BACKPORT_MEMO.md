# Memo: fixing Q61 (large results fill the engine heap) on older OpenSearch lines

Written 2026-12-19. For: the owner. Status: a plan, nothing backported yet.

## The question

Q61 is fixed in 0.18.1 (OpenSearch 3.10.1, Java 21; PR #464). Which older lines have the bug, and is a backport worth it?

## What was checked (2026-12-19, read only)

The fix replaces `Stream.ofAll(hits)...` with `Iterator.ofAll(...)` at 8 places. On each older release branch I read the same files
(`DiscreteElementVertexController`, `JoinStep`, `UniBulkStep`) and found the same `Stream.ofAll(...)` calls:

| Line | Version | OpenSearch | Java | Same code at the 3 files checked | Support status (releases page) |
|---|---|---|---|---|---|
| `release/0.8.x` | 0.8.0 | 1.3.0 | 8 | yes | distribution only |
| `release/0.9.x` | 0.9.1 | 2.x | 8 | yes | not maintained |
| `release/0.10.x` | 0.10.1 | 2.19.7 | 11 | yes | **maintained** |
| `release/0.11.x` to `0.17.x` | 0.11.0 to 0.17.1 | 3.10.1 | 21 | not read; 0.18.0 has the bug, so these older lines very likely do | superseded by 0.18.x |

**Not checked:** the other 5 of the 8 sites on the 0.8 to 0.10 branches, and whether those branches use the same javaslang
version (2.0.4 on 0.18). The bug is in javaslang's `Stream.flatMap`, which keeps the head of its source; it does not depend on
OpenSearch. So the line's OpenSearch version should not change the cause. That is an inference; the measurement was made
on 0.18 only.

## Recommendation

1. **Backport to `release/0.10.x` and ship 0.10.2.** It is the only older line still marked maintained, and it is the line for
   OpenSearch 2.19 (the managed versions many AWS users run). The patch is the same 8 one-line changes.
2. **Do not backport to 0.8.x and 0.9.x** unless a user asks: both are unmaintained, and 0.8.x is not even published as an image. Say so in the
   0.10.2 notes: "0.8 and 0.9 have the same flaw; upgrade to 0.10.2."
3. **Do not backport to 0.11 to 0.17.** Same OpenSearch and Java as 0.18.1, and 0.18.1 is a drop-in patch ("replace the
   image and restart"). Point users at 0.18.1.

## How (for 0.10.x)

1. Branch `release-0.10.2-picks` from `release/0.10.x`. Cherry-pick the code and tests of #464 (not the generated dashboard
   file, the site or ROADMAP, which differ on that branch; the docs go in the prep PR). Expect conflicts only if those files changed; the
   8 edits are a one-line swap each.
2. Check the swap compiles on Java 11 and with the javaslang version on that branch: `Iterator.ofAll(Iterable)` exists in
   javaslang 2.0.x. Confirm in the build.
3. Run the two tests of #464 (`DiscreteLargeScanMemoryTest`, `UniBulkStepMemoryTest`) against the old code first: they must
   fail there (they fail before the fix on 0.18). The first is written against an embedded OpenSearch; the embedded node on 0.10.x is on
   OpenSearch 2.19, so the test may need its setup adjusted.
4. Then the unipop-core, fuse-dv-unipop and fuse-dv-core suites, the Docker e2e (CI) and the release flow used for 0.17.1 and 0.18.1: prep PR into
   `release/0.10.x` (poms, notes `v0.10.2.md`, releases page, timeline, ROADMAP, site), date and coverage PR, tag `v0.10.2`, GitHub
   release, published-image e2e, post-release PR into `main`.
5. **Prove it on AWS on OpenSearch 2.19, not only locally:** a large smoke run on a 2.x domain (`opensearch_version=2.19`, 2,000,000 rows,
   2 GB engine heap, created domain so nothing is left billing). The smoke workflow takes the version as an input, but the engine image has to be
   the 0.10.2 one (`engine_image`); the standing-domain and `engine_image` inputs exist only on `main` and the
   `aws-smoke` environment only deploys from `main`, so run the workflow from `main` with `engine_image` set to the published tag.

## Cost and time

About $5 to $9 and 1.5 to 2 active hours, most of it CI and one AWS run (a few dollars for a created r8g.medium domain for under an hour; the
earlier standing-domain run cost is not measured). Sonnet runs the pick and release steps; Opus is needed only if the picks do not apply
cleanly or a test behaves differently on 2.19.

## Risks

- A test that needs an embedded node may not compile or start the same way on the old branch.
- Java 11 and 8 builds: the fix uses no new language features, but 0.10.x builds and tests on 11 (and 17), so check the CI matrix on that branch.
- The measured 0.9 KB a row comes from 0.18. On 2.19 the number may differ; the AWS run settles it.
- The same bug may exist in other sites that the 8 edits do not cover, on any line. The new tests would not see them. See the prevention list
  (small-heap e2e step, a rule against `Stream.ofAll` on hits) before the backport, so the same checks run on 0.10.x.

## Decision needed

Approve a 0.10.2 backport (steps above), and say whether 0.8 and 0.9 get a note only.
