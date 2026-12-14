# STATE

Phase: execution
Updated: 1797288804
AVAILABLE: PAY-004 PAY-030 PAY-042 PAY-043 PAY-044 
CLAIMED: PAY-041 
BLOCKED: -
REVIEW: PAY-038 
INTEGRATED: (37; last 12) ... PAY-027 PAY-028 PAY-029 PAY-031 PAY-032 PAY-033 PAY-034 PAY-035 PAY-036 PAY-037 PAY-039 PAY-040 
CANCELLED: -

Claims (first 24; status --task ID shows detail):
PAY-038 | REVIEW | javi-2 | until 1797303038
PAY-041 | CLAIMED | jaavrj-1 | until 1797291424

Blockers: BLOCKED tasks; use status --task ID --summary.
Current decisions (last 5):
- 1797092202 | deadline lease/PAY-037/1797042281 | REQUIRES_RECOVERY | Claim kept; read the summary and use release --expired --read-summary. No work is deleted.
- 1797286050 | PAY-038 | texto: Invitar a esta tienda a AURA | Why: lo lee quien paga, no la tienda
- 1797288476 | PAY-041 | registrar() desde app/mcp/__init__.py | Why: FastMCP se reconstruye en cada lifespan
- 1797288608 | allow | JaavRJ | test change: PAY-038 | Why: prueba del reenviador borrado, como pide el criterio
- 1797288804 | plan --amend | JaavRJ/JaavRJ | amended: PAY-041 Paths: server/app/mcp/negocios.py, server/tests/test_mcp_negocios.py, docs/mcp.md → server/app/mcp/negocios.py, ser

Global next step: available P0; else review PRs, tests, demo, rehearsal.
Why: bounded snapshot to resume without rereading history.
