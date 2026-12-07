# 1. Keep Java and build a modular monolith

Status: accepted, 2026-12-07

## Context

The original project is a Java console application whose value is its object
model and design patterns. The new system needs a web API, persistence,
authentication and a browser UI, and it has to run on free hosting.

## Decision

Keep Java (25, the current LTS) and build one Spring Boot service organised by
feature, with framework-free domain packages. There is one deployable unit and
one database.

## Consequences

- The domain model and patterns from the original carry over and can be traced.
- One process is cheap to host and has no network calls between services.
- Module boundaries are enforced by ArchUnit rules, not by separate
  deployments. Splitting later is possible but not planned.
- The JVM's memory and startup cost on a 512 MB instance had to be measured
  before committing (see `measurements/`).
