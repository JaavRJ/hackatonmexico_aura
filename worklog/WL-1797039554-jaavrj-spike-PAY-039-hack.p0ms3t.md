# worklog/WL-1797039554-jaavrj-spike-PAY-039-hack.p0ms3t.md · PAY-039

## Live summary
- Done: Claim created; implementation pending
- Decision: Own branch and worktree
- Why: Parallel work without touching the main checkout
- Failing: No validation run yet
- Commands: `cd server && python -m pytest -q tests/test_mcp_spike.py`
- Next: agregar la dependencia y probar `app.mount("/mcp", …)`. Las rutas se descubren solas, pero montar una app ASGI sí toca `main.py`: dejarlo dicho en el PR.

## History
- 1797039554 | CLAIMED | jaavrj-spike | claim; next: agregar la dependencia y probar `app.mount("/mcp", …)`. Las rutas se descubren solas, pero montar una app ASGI sí toca `main.py`: dejarlo dicho en el PR.
