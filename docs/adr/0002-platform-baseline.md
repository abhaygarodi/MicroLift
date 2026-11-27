# 0002 - Spring Boot 4.1, Java 21, MySQL 8.4

**Status:** Accepted | **Date:** 2026-11-27

## Context
Version 1 runs Spring Boot 3.2.5 on a mix of Java 17 and 21, against MySQL 8.0. Free
security patches for the Spring Boot 3.x line ended in June 2026 and MySQL 8.0 reached end
of life in April 2026. The code base is about 2,000 lines with no tests.

## Decision
- Spring Boot 4.1.x on Java 21 for every service, with one parent POM managing versions.
- MySQL 8.4 LTS locally and on Amazon RDS.
- One schema and one database user per service; no cross-schema joins.
- Schema changes only through Flyway; Hibernate runs with `ddl-auto=validate`.

## Consequences
The upgrade is done before features are rewritten, while it is cheap. Tests run against a
real MySQL 8.4 in Testcontainers, never an in-memory substitute.
