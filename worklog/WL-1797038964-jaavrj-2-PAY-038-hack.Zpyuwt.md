# worklog/WL-1797038964-jaavrj-2-PAY-038-hack.Zpyuwt.md · PAY-038

## Live summary
- Done: Claim created; implementation pending
- Decision: Own branch and worktree
- Why: Parallel work without touching the main checkout
- Failing: No validation run yet
- Commands: `JAVA_HOME="C:/Program Files/Java/jdk-17" ./gradlew :app:testDebugUnitTest --tests "com.aura.mvp.payments.*"`
- Next: buscar dónde `PayScreen` llama a `ExternalQrForwarder` y cambiar esa rama.

## History
- 1797038964 | CLAIMED | jaavrj-2 | claim; next: buscar dónde `PayScreen` llama a `ExternalQrForwarder` y cambiar esa rama.
