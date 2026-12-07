# DESIGN (provisional, PAY-002): caja del comercio y panel del respaldo

Hereda la paleta del modo Simple de AURA (`app/.../ui/simple/SimpleComponents.kt`). Provisional: se congela con
`/uak-design-lock` antes de construir las pantallas (PAY-007, PAY-009).

## Reglas
- Texto normal ≥ 20 px (Android ≥ 20 sp); cifras y estados ≥ 48 px. Botones y tarjetas ≥ 72 px de alto.
- **Contraste ≥ 7:1 (WCAG AAA)** en todo texto. Las proporciones de abajo están medidas con la fórmula WCAG 2.x.
- El estado nunca depende solo del color: siempre hay texto y un ícono.
- Español claro y sin jerga ("Esperando a Laura…", no "Pending").
- Tipografía del sistema (`system-ui, -apple-system, "Segoe UI", Roboto, sans-serif`), peso 600 para estados.
- Con `prefers-reduced-motion`, nada se anima (solo cambia el texto).

## Paleta clara (por defecto)
| Token | Color | Uso | Contraste |
|---|---|---|---|
| `bg` | `#FDFCF8` | fondo | — |
| `ink` | `#111111` | texto | 18.4:1 sobre `bg` |
| `muted` | `#555555` | texto secundario | 7.3:1 sobre `bg` |
| `accent` | `#7A1F45` | botón principal (texto blanco) | 9.7:1 sobre `bg`; blanco 10.0:1 |
| `help` | `#9E0F24` | error / vencido | 8.0:1 (el `#C4152F` de AURA da 5.9:1: **no usar para texto**) |
| `ok` | `#0B5D2A` | "¡Pagado!" (texto o fondo con texto blanco) | 7.8:1 sobre `bg`; blanco 8.0:1 |
| `pressed` | `#FFD23F` | foco / presionado (texto `ink`) | 13.1:1 |

## Paleta oscura
| Token | Color | Contraste sobre `#14161B` |
|---|---|---|
| `bg` | `#14161B` | — |
| `ink` | `#EEF0F4` | 15.9:1 |
| `muted` | `#A3AAB6` | 7.7:1 |
| `accent` | `#E48AB2` (texto `#1A0D13`, 7.7:1) | 7.4:1 |
| `help` | `#FF9AA6` (el `#FF6B7D` de AURA da 6.6:1) | 9.0:1 |
| `ok` | `#7EE2A0` | 11.4:1 |

## Estados de la caja (PAY-007)
1. **Cobro:** monto grande y QR al centro (mínimo 280 × 280 px, margen blanco de 4 módulos).
2. **"Esperando al respaldo de <nombre>…"**: el QR **se oculta** (evita el doble pago), con texto `ink` ≥ 48 px y un
   indicador sin animación con reduced motion.
3. **"¡Pagado!"**: fondo `ok`, texto blanco ≥ 96 px, monto y `transactionId` abajo en 20 px.
4. **Vencido / por conciliar:** texto `help`, con la acción "Cobrar otra vez".

## Panel del respaldo (PAY-009)
Una columna (≤ 640 px), tarjetas ≥ 72 px: respaldos y su estado, reglas (límite diario, máximo por pago, comercios,
horario) y el historial con `transactionId`.
