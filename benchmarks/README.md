# Benchmarks

| Directory | What it is |
|---|---|
| [engine](engine/README.md) | Latency and OpenSearch work per query for the Dragons playground (`bench.py`), data scaling, version comparison, full-response snapshots. CI runs it on every pull request and fails on more OpenSearch work than `engine/baseline.json`. |
| [report](report/) | `benchmark_report.py` renders `docs/benchmarks/aws.html` from the AWS smoke results in `docs/benchmarks/aws/*.json`. |

Run the engine benchmark against a running quickstart stack: `python3 benchmarks/engine/bench.py --load`.
Render the AWS page: `python3 benchmarks/report/benchmark_report.py --write` (`--check` fails if it is stale).
Unit tests: `python3 -m unittest discover -s benchmarks/engine -p 'test_bench.py'` and
`python3 -m unittest discover -s benchmarks/report -p 'test_benchmark_report.py'`.

Published results: [docs/benchmark.md](../docs/benchmark.md), `docs/benchmark-results/` and `docs/benchmarks/`.
