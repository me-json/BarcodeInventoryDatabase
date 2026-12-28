# Development and tests

Use JDK 17 or newer and Maven. Application sources live in `src/` and JUnit tests in `test/`. See the [README](README.md) for local startup.

## Fast feedback

Run `mvn test` for configuration checks and the scanner workflow on temporary SQLite databases. PostgreSQL tests are skipped without a test URL. The MQTT integration test opens an ephemeral loopback port, verifies authentication and simulates scanner reconnects. No physical scanner, separate broker or production data is needed.

The HTTP test opens a temporary loopback listener and checks authentication, input validation and isolated selections. Serial framing tests use byte chunks. Before deploying physical equipment, verify the actual port, speed and line terminators.

## Verify both drivers

Use a dedicated disposable PostgreSQL database and a role allowed to create schemas. Supply `TEST_POSTGRES_PASSWORD` through the test environment if needed.

```sh
export TEST_POSTGRES_URL=jdbc:postgresql://127.0.0.1:5432/inventory_test
export TEST_POSTGRES_USERNAME=inventory_test
mvn package
```

Check that `PostgresBarcodeProcessorTest` ran without skips. Each PostgreSQL test creates a unique schema and drops it after the test. SQLite uses temporary files for independent connections. Both suites also start from a frozen pre-history schema to verify existing timestamps, assignments and the first movement after upgrade. Both suites exercise committed writes, competing writers and rollback on history failure. Tests use separate settings from the application. Never point them at production.

## Continuous integration

The [workflow](.github/workflows/test.yml) runs `mvn verify` and checks the Surefire XML reports for both database suites. Missing reports, empty suites and skipped database tests fail the job. The database credentials exist only for the temporary CI service.

## Reviewing a change

- Add a regression test for any changed scan behavior. Run both suites for SQL changes.
- Keep local credentials, databases and generated artifacts out of Git.
- Review the README, configuration examples, deployment guide and changelog for every change. Update the [decision notes](ARCHITECTURE.md) when a design choice changes and the [roadmap](ROADMAP.md) when a feature ships.
- Test scanner and presentation changes separately against a local broker and a database copy. The Java suite does not exercise hardware or Datasette.
