# Isolated ShenYu client candidate validation

This directory is CI-only material for five prepared client patches. Each job checks out the corresponding public Apache repository at its fixed base commit, verifies the patch SHA256, applies only that candidate with `git apply --index`, and requires `git write-tree` to equal the local candidate tree recorded in `manifest.json`. The base commit remains HEAD; source identity is established by the verified index tree, not by pretending that the candidate commit exists upstream.

The workflow checks the tree and tracked working files again after testing. Raw command logs, exact exit codes, source identities, workflow commit, run ID and attempt are uploaded even when a job fails. Each command preserves its exit code. There is no `continue-on-error`, publishing action, PR creation or comment step.

## Executed scope

- Python: the two candidates independently on 3.7, 3.8, 3.9 and 3.10. The original `pytest --cov=./ --cov-report=xml test` command runs after the upstream dependencies; the decorator candidate additionally installs `test/requirements.txt`. The runner is Ubuntu 22.04 instead of the old upstream Ubuntu 20.04. Coverage is retained as an artifact, not uploaded to Codecov.
- Go: the single candidate on Go 1.17.x and the original test-matrix versions 1.14.x, 1.15.x and 1.16.x. Every version attempts `go build -v ./...` and `go test ./example/etcd_client -count=1 -v`. The candidate has four etcd tests. The official etcd 3.5.4 binary runs as one real local node; its downloaded archive is SHA256-verified. A failing legacy build or test additionally runs the same commands on a fresh unmodified base in the same job. The original candidate failure remains a job failure.
- Rust: both candidates on Linux stable, plus independent base/candidate jobs on the declared MSRV 1.71.0. Every job attempts `cargo fmt --all -- --check` and `cargo test --workspace --all-features -- --skip test_login --skip build_client` with its explicit toolchain. Those filters exclude exactly one existing `test_login` and two existing `build_client` tests that require Admin. Jobs are named accordingly. Dependency resolution runs from the repository manifests without copying a private Cargo.lock or forcing newer Rust; any generated lockfile is preserved. Compilation or resolution failures remain failures, with the same MSRV command on the original base available for comparison.

There are 18 independent matrix jobs: eight Python, four Go, two Rust stable and four Rust MSRV jobs. Each Rust job uses its own target directory.

## Not covered by this workflow

The three-node etcd topology and other Go registry backends are not exercised. The separate legacy Go lint workflow is not reproduced. Rust's original 14 platform/channel rows, release-mode variants, example processes and real Admin integration are not reproduced. Python's original Ubuntu 20.04 runner and external Codecov status are not reproduced. Existing local license-check evidence is separate from these jobs. A successful scoped job must not be described as the full upstream CI matrix passing.

The workflow runs for push branches matching `codex/client-candidate-ci-*`. Its only repository permission is `contents: read`.
