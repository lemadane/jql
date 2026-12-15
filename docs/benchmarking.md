# Reproducible benchmarks

The separate `benchmarks` module uses JMH 1.37. No benchmark dependency enters the core artifact. Workloads cover raw JDBC, default virtual dispatch, compilation, record/POJO mapping and small transactional batches.

```sh
./gradlew :benchmarks:jmh
./gradlew :benchmarks:jmh -PjmhArgs='.*virtualDispatch.* -wi 3 -i 5 -f 2 -prof gc -rf json -rff build/jmh-platform.json'
./gradlew :benchmarks:jmh -PexistingVirtualThreads -PjmhArgs='.*virtualDispatch.* -wi 3 -i 5 -f 2 -prof gc -rf json -rff build/jmh-virtual.json'
```

The last command installs a JMH CUSTOM executor whose benchmark loops already run on virtual threads. It avoids measuring a new dispatch per operation when testing the existing-virtual-thread case. Warmup/measurement loops are owned by JMH, not by the library.

Throughput, AverageTime and SampleTime modes are configured. SampleTime reports latency percentiles, including p95/p99; `-prof gc` reports allocation. Each thread owns an isolated SQLite file, so increasing JMH threads measures independent database access, not shared-server contention. Raw JDBC and Jql both open/close a connection each query and use a 30-second query timeout. Mapping and compilation are isolated from database execution.

For a smoke run only:

```sh
./gradlew :benchmarks:jmh -PjmhArgs='.*compilation.* -wi 0 -i 1 -r 100ms -f 0 -bm avgt'
```

A short nonforked smoke run validates harness wiring; its numbers are not reliable performance results. No speedup claims are made. A full comparative campaign, shared PostgreSQL/MySQL concurrency, connection-pool utilization, CPU/memory consumption and reproducible published results remain outstanding. Record OS/JDK/CPU/driver/database settings and connection limits alongside all results.
