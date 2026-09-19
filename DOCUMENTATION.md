# NexOS — Documentation Index

NexOS treats documentation as an engineering system: architecture, current state, implementation tasks, verification evidence, and resume instructions are intentionally separated.

## Start here

1. **project_analysis/NEXOS_DEVELOPMENT_MASTER.md** — complete Phase → Stage → Sub-stage → Requirements → Procedure → Verification → Outcome specification.
2. **project_analysis/Complete_Phases_and_Summerized.md** — current resumed-development roadmap and immediate resume point.
3. **project_analysis/project-analysis.md** — observed repository audit.
4. **project_analysis/README.md** — recovery/task hub.
5. **architectures/** — intended product, technical, UI and security architecture.

## Documentation hierarchy

```
DOCUMENTATION.md
      |
      +--> architectures/                 Design authority
      |
      +--> project_analysis/              Current-state authority
              |
              +--> Complete_Phases...      What to do next
              +--> task-*.md               Workstream procedures
              +--> NEXOS_DEVELOPMENT_MASTER.md
                                           Phase/stage verification model
```

## Authority rules

- **Architecture:** What should NexOS be?
- **Project analysis:** What exists and what remains?
- **Task documents:** How should a specific workstream be implemented?
- **Resumed roadmap:** What is the current next step?
- **Master development specification:** How are phases and stages planned, implemented and verified?
- **Security architecture:** Authoritative for security-boundary decisions.

## Phase status rule

`VERIFIED` requires implementation evidence, applicable automated tests/builds, runtime checks, and security/isolation checks where relevant. Documentation alone never makes work verified.

## AI continuation rule

A coding agent must read the master specification, current roadmap, relevant task, relevant architecture, and actual source/tests before changing code. It must preserve unrelated user changes and must never weaken the privilege boundary for convenience.
