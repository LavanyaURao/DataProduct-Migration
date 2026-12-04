# DataProduct-Migration

[![Java CI](https://github.com/LavanyaURao/DataProduct-Migration/actions/workflows/ci.yml/badge.svg)](https://github.com/LavanyaURao/DataProduct-Migration/actions/workflows/ci.yml)

A production-ready Java 17 CLI migration engine that automates **schema translation**, **high-throughput extraction**, **cloud staging**, **bulk loading**, and **row-count reconciliation** from **SQL Server / Azure SQL Database** to **Snowflake** via **Azure Data Lake Storage (ADLS) Gen2**.

Supports **one-time historical loads (`full`)**, **watermark-based incremental upserts (`incremental`)**, and **SQL Server Change Data Capture (`cdc`)** with `INSERT`, `UPDATE`, and `DELETE` replication.

---

## Architecture

```mermaid
flowchart LR
    SQL["SQL Server / Azure SQL"] -->|"1. JDBC Metadata & Streaming Extract"| APP["DataProduct-Migration CLI (Parallel Workers)"]
    APP -->|"2. DDL Translation (PKs & Types)"| SF_DDL["Snowflake DDL Deploy"]
    APP -->|"3. Direct GZIP Chunk Stream (100-250 MB)"| ADLS["Azure Data Lake Storage Gen2"]
    ADLS -->|"4. COPY INTO / MERGE INTO"| SF_DATA["Snowflake Target Tables"]
    SQL -.->|"5. Row-Count Reconciliation"| VAL["DataValidator & Audit Tables"]
    SF_DATA -.-> VAL
    VAL --> REP["Console Table + JSON Report"]
```

---

## Key Features

- **Full, Incremental & CDC Modes**
  - `full`: Translates schemas with `CREATE OR REPLACE TABLE` (preserving `NOT NULL` and `PRIMARY KEY` constraints) and performs bulk `COPY INTO`.
  - `incremental`: Tracks high-water marks per table in Snowflake (`MIGRATION_WATERMARKS`), extracts new/updated rows, and merges them via temporary staging tables + `MERGE INTO`.
  - `cdc`: Integrates with SQL Server Change Data Capture (`cdc.fn_cdc_get_net_changes_*`) and Change Tracking, tracking LSNs and replicating `INSERT`, `UPDATE`, and `DELETE` operations into Snowflake.
- **High-Throughput Streaming & Parallelism**
  - Streams JDBC `ResultSet` rows directly into **RFC 4180-escaped, GZIP-compressed chunk files** (configurable 100–250 MB chunks optimal for Snowflake parallel `COPY INTO`) with zero uncompressed CSV overhead on disk.
  - Processes multiple tables concurrently using a configurable worker thread pool (`--threads`).
- **Accurate SQL Server → Snowflake Type Mapping**
  - Handles `IDENTITY` columns (`int identity` → `INTEGER`, `bigint identity` → `BIGINT`), `VARCHAR(MAX)`/`NVARCHAR(MAX)`, `DECIMAL`/`NUMERIC` precision clamping, `MONEY`, `DATETIMEOFFSET` → `TIMESTAMP_TZ`, `UNIQUEIDENTIFIER`, `XML`/`JSON` → `VARIANT`, and reserved-keyword identifier quoting.
- **Data Validation, Audit & Idempotent Resume**
  - Parses exact `rows_parsed`, `rows_loaded`, and `errors_seen` from Snowflake's `COPY INTO` result set.
  - Reconciles source vs. target `COUNT(*)` per table, persists run metrics in Snowflake `MIGRATION_AUDIT`, prints a summary table, and writes a structured JSON report (`migration_report_<runId>.json`).
  - `--resume` automatically skips tables that already succeeded in the latest run.
- **Enterprise Security & Packaging**
  - Environment variable interpolation (`${ENV_VAR}` and `${ENV_VAR:default}`) in `config.properties`.
  - Supports **Snowflake Key-Pair (JWT) authentication** as well as password auth.
  - Supports **ADLS Gen2 Connection String**, **SAS Token**, and **Azure Managed Identity (`DefaultAzureCredential`)**.
  - Packages into a single executable fat JAR via `maven-shade-plugin`, plus an optional **yGuard bytecode obfuscation** release profile (`-Pobfuscate`).

---

## Prerequisites

1. **Java 17+** and **Maven 3.9+**
2. A **SQL Server / Azure SQL** source database
3. An **Azure Data Lake Storage Gen2** container
4. A **Snowflake** account configured with a storage integration, external stage, and GZIP CSV file format — see [`sql/snowflake_setup.sql`](sql/snowflake_setup.sql) for ready-to-run SQL.

---

## Quickstart

### 1. Build & Run Tests
```bash
mvn clean test package
```
This runs the full JUnit 5 + H2 integration test suite and creates the executable fat JAR:
```text
target/DataProductMigration-2.0.0.jar
```

### 2. Configure Credentials
Copy the template and fill in your values (or export environment variables referenced via `${VAR}`):
```bash
cp config.properties.example config.properties
```

### 3. Preview with Dry Run (Generates DDLs Only)
```bash
java -jar target/DataProductMigration-2.0.0.jar --config config.properties --dry-run
```

### 4. Execute Full Migration
```bash
java -jar target/DataProductMigration-2.0.0.jar --config config.properties --mode full --threads 4 --validate
```
*(Backward-compatible syntax `java -jar target/DataProductMigration-2.0.0.jar config.properties` is also supported.)*

---

## CLI Reference

```text
Usage: data-product-migration [-hV] [--dry-run] [--keep-local-files] [--resume]
                              [--[no-]validate] [--validate-only] [-c=<file>]
                              [-e=<t1,t2>] [-m=<mode>] [-t=<t1,t2>]
                              [--threads=<n>] [<config-file>]

  -c, --config <file>          Path to external config.properties file
  -m, --mode <mode>            Migration mode: full, incremental, or cdc
  -t, --tables <t1,t2>         Comma-separated tables to include
  -e, --exclude-tables <t1,t2> Comma-separated tables to exclude
      --threads <n>            Concurrent table worker threads
      --dry-run                Generate Snowflake DDLs locally without executing
      --[no-]validate          Toggle post-load row count reconciliation
      --validate-only          Only reconcile row counts without moving data
      --resume                 Skip tables already marked SUCCESS in MIGRATION_AUDIT
      --keep-local-files       Retain local .csv.gz staging files after load
  -h, --help                   Show help message
  -V, --version                Print version info
```

### Common Workflows

- **Incremental Watermark Sync**:
  ```bash
  java -jar target/DataProductMigration-2.0.0.jar -c config.properties -m incremental -t Employees,Orders
  ```
- **SQL Server CDC Sync**:
  ```bash
  java -jar target/DataProductMigration-2.0.0.jar -c config.properties -m cdc
  ```
- **Resume After Partial Failure**:
  ```bash
  java -jar target/DataProductMigration-2.0.0.jar -c config.properties --resume
  ```
- **Reconcile Existing Tables Only**:
  ```bash
  java -jar target/DataProductMigration-2.0.0.jar -c config.properties --validate-only
  ```

---

## Optional Obfuscated Release Build (yGuard)

To build an obfuscated release JAR using yGuard (keeping `Main` and public model contracts intact):

```bash
mvn clean package -Pobfuscate
```

This outputs `target/DataProductMigration-2.0.0-obfuscated.jar` and a mapping log at `target/yguard-log.xml`.

---

## Sample Reconciliation Output

```text
+--------------------------+---------------------+------------+------------+------------+---------+-----------+
| DATA PRODUCT MIGRATION SUMMARY  |  Run ID: 20261204_201501_a3f91b  |  Mode: FULL                            |
+--------------------------+---------------------+------------+------------+------------+---------+-----------+
| Table                    | Status              |     Source |     Loaded |     Target | Valid?  | Time (ms) |
+--------------------------+---------------------+------------+------------+------------+---------+-----------+
| Attendance               | SUCCESS             |       6000 |       6000 |       6000 | PASS    |       812 |
| Departments              | SUCCESS             |         10 |         10 |         10 | PASS    |       245 |
| EmployeeProjects         | SUCCESS             |        200 |        200 |        200 | PASS    |       310 |
| Employees                | SUCCESS             |        200 |        200 |        200 | PASS    |       335 |
| Projects                 | SUCCESS             |         10 |         10 |         10 | PASS    |       230 |
| Salaries                 | SUCCESS             |        200 |        200 |        200 | PASS    |       298 |
+--------------------------+---------------------+------------+------------+------------+---------+-----------+
| Totals: 6 table(s) | Succeeded: 6 | Skipped: 0 | Failed: 0 | Rows Loaded: 6620 | Duration: 1124 ms
+--------------------------+---------------------+------------+------------+------------+---------+-----------+
```
