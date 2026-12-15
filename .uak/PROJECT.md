# PROJECT · Hackatón México 2026 — AURA Respaldo (nombre por fijar) (sprint mode)

> Filled in by `/uak-setup` with the human at minute 0. uak reads the flat fields of the last block from
> the remote `main`, so a stale worktree can never change permissions.

## Event
| Field | Value |
|---|---|
| Event / challenge | Hackatón México 2026 · tema libre con la API de pey (CoDi) · https://hackatonmexico.com · reglas: https://hackatonmexico.com/reglas |
| Start | 2026-12-04 16:00 America/Mexico_City (inicio de este repo; el hackatón arrancó el 14 nov) |
| Official deadline | **2026-12-15 23:59** America/Mexico_City: **postulación y entrega cierran a la misma hora** (reglas §5 y §10, verificado 2026-12-09) · portal: https://pey.build |
| Freeze | 2026-12-15 20:30 CDMX (`Freeze-Epoch: 1797388200`) |
| Clean rehearsal / plan B | Video plan B v1: pendiente · ensayo limpio: 2026-12-15 21:59 |
| Internal submission | 2026-12-15 22:59 |
| Humans | JaavRJ: líder, producto y Android · submission owner: JaavRJ (provisional: el equipo se puede ampliar, máx. 10; la lista final debe coincidir con el portal) |
| Agents | javi-1, javi-2 |
| Machines | laptop Windows (Git Bash) + teléfono Android de pruebas · ports already taken: — |

## Official rubric (weights sum to 100)
| ID | Criterion | Weight | Evidence in the demo |
|---|---|---:|---|
| C1 | Uso de CoDi y de la API de pey | 30 | Pasos 1, 2, 4 y 5 de IDEA §4: push, QR y link reales + webhooks + conciliación |
| C2 | Impacto y relevancia | 25 | Pitch: ley de pagos digitales, homologación de Banxico, ENIF, Condusef (IDEA §10) |
| C3 | Ejecución técnica | 15 | Máquina de estados, webhooks verificados, agente operando apps |
| C4 | Experiencia y diseño | 15 | Modo Simple, voz, un toque, contraste 7:1 |
| C5 | Originalidad | 15 | Pago del lado del pagador; CoDi como prueba de identidad |

## Event rules
| Topic | Confirmed rule | Source |
|---|---|---|
| AI use / prior code | IA permitida sin declararla. Solo cuenta el trabajo del 14 nov al cierre; los componentes previos se declaran: **AURA (desde sep 2026) es componente previo**; todo lo de pagos es nuevo | https://hackatonmexico.com/reglas |
| Integración obligatoria | Generar al menos un Mensaje de Cobro CoDi con el API de pey y reaccionar a su resultado (6.2). Una simulación no cuenta | https://hackatonmexico.com/reglas |
| Giros y prácticas (sección 7) | Prohibida la concentración de pagos de terceros y cobrar a cuentas que no sean del titular de las credenciales; no engañar al pagador; no cobros masivos no solicitados; no revender el API (sí puntos de venta propios). Zonas grises → legal@pey.mx antes del 15 dic; giros sensibles se declaran al postular | https://hackatonmexico.com/reglas |
| Format and video limits | Descripción ≤ 500 palabras; demo pública (APK con credenciales de prueba si hay login); video ≤ 3 min con un cobro CoDi completo; instrucciones de prueba ≤ 1000 palabras; declaración de componentes previos; lista de integrantes | https://hackatonmexico.com/reglas (sección 10) |
| Data and licenses | AURA es MIT. Datos mínimos (nombre, celular, montos). Claves solo en `.env` / `local.properties`, nunca en el APK ni en el repo | — |

## Plan B
- A video of the whole flow at `docs/demo/plan-b.mp4` (v1 at 2026-12-08, final at T−2 h). Use it if the network, the bank's push, the mic or the pey API fails.

## Executable config
A human sets `yes`. A missing field means `no`.

```text
Mode: sprint
Backlog-Proposed-Epoch: 1796429396
Backlog-Approved: yes
Autonomy: yes
Auto-Merge: yes
Review-Mode: claims
Plan-Channel: claims
Freeze-Epoch: 1797388200
Lease-Seconds: 2700
Review-Lease-Seconds: 14400
Events-Per-Session: 100
Checkpoint-Percent: 60
Merge-Lease-Seconds: 1800
Merge-Wait-Seconds: 180
Max-Parallel-Subagents: 4
Opus-Subagents-Per-Session: 2
Pace: auto
Subagent-Hard-Cap: 6
Strong-Hard-Cap: 3
Subagents-Per-Session: 40
Subagents-Per-Machine: 8
Subagent-Burst-Per-Minute: 6
Max-Worktree-Agents: 6
Blackbox: on
Additive-Paths: -
```
