# AURA: usabilidad, revisiones y configuración

14 de octubre de 2026. Actualizado el 4 de diciembre de 2026.

> Las secciones «Comportamiento implementado» y «Configuración» describen el **modo Normal**. El modo Simple, las respuestas sugeridas y el uso sin internet están en «Lo agregado después».

## Comportamiento implementado

- El progreso aparece en una barra compacta superior con texto de 18 sp que puede ocupar varias líneas y un botón Cancelar de al menos 64 dp. No hay tarjeta de progreso inferior.
- No se muestra una revisión inicial adicional en cada tarea. La edición se conserva al corregir una petición fallida.
- Antes de acciones finales reconocidas —enviar, publicar, compartir, llamar, comprar, instalar, guardar y confirmar formularios, entre otras— se muestra una pregunta breve en una ventana superior, sin oscurecer la app ni ocupar toda la pantalla. Confirmar (verde) autoriza ese paso; Cancelar (rojo) devuelve el control sin ejecutarlo. El mensaje o formulario permanece visible en la aplicación. La pregunta incluye el destinatario o nombre de app si puede identificarse; no los inventa.
- Las acciones detectadas como sensibles requieren revisión incluso en modo turbo. La validación también considera nombres de recursos de botones sin texto.
- La aprobación se descarta si cambió la aplicación o la instantánea de controles, destinatario o texto. Se vuelve a comprobar antes de la ejecución. Los controles se siguen resolviendo y verificando en vivo al ejecutar.
- La revisión puede permanecer abierta mientras el usuario lee; ese tiempo no consume el presupuesto de navegación. La cancelación de la corrutina nunca autoriza una acción.
- Se conserva una identidad de acciones finales intentadas durante la tarea para no repetir un envío o una operación incierta automáticamente. Una autorización de permiso no impide un envío posterior diferente.
- El desbloqueo de emergencia con cinco toques ahora también solicita la cancelación de la tarea.
- Los avisos desaparecen automáticamente en un máximo de ocho segundos. Cancelar muestra un aviso neutral breve, sin marca de éxito ni invitación a corregir. Tocar un error permite editar la petición; no reintenta automáticamente una operación que pudo haberse realizado.

## Configuración

Desde Configurar AURA se guardan automáticamente:

- Modo turbo, desactivado inicialmente. Omite las confirmaciones finales habituales. Su activación explica que puede enviar mensajes o iniciar llamadas sin revisión. Las acciones sensibles detectadas mantienen su confirmación.
- Aplicación de mensajería preferida: preguntar siempre, WhatsApp, Telegram, Signal, Messenger o SMS. Es una preferencia de AURA; no cambia la app predeterminada de Android. Una aplicación indicada en la petición tiene prioridad. Si falta una elección, AURA la pregunta.
- Lectura en voz alta de revisiones y resultados. Las preguntas de aclaración conservan su flujo de conversación.
- Espera por silencio de 3, 5, 8 o 10 segundos. Se aplica al autoenvío y a las opciones del reconocedor de Android; cada motor puede interpretar estas opciones de forma diferente.

## Lo agregado después

### Modo Simple («Ver esta pantalla más simple», en la hoja de AURA)

- Redibuja la pantalla de la app con pocas tarjetas grandes (mínimo 72 dp), un ícono de un catálogo fijo, un globo con lo que AURA dice y «Ver la app normal» para salir.
- Tres grados en «Pantallas más simples»: **Ligero** (atajos sobre la app), **Tarjetas** (predeterminado) y **Guiado** (una pregunta, siempre en voz alta). En Tarjetas la voz depende de la preferencia de resultados hablados.
- Tocar una tarjeta hace la tarea completa y muestra la respuesta en grande, con «Regresar».
- Una tarjeta sensible avisa «te pido confirmar» y abre una confirmación («Sí, continuar» / «No, regresar»), también en modo turbo.
- Tarjeta roja para llamar al familiar guardado; sin el permiso de llamadas abre el marcador.
- En apps protegidas (bancos, IMSS Digital, SAT) solo lee la pantalla y dice dónde tocar; no toca nada.
- Los datos grandes y las cifras del resultado se comparan con la pantalla; lo que no aparece no se muestra.
- Colores propios (`SimpleColors`, claro y oscuro), distintos de `AuraPalette`.

### Respuestas sugeridas

- Propone respuestas a mensajes de WhatsApp, Telegram y Mensajes (grupos todavía no). No envía nada hasta que la persona elige una.
- Requiere «Acceso a notificaciones»; la sección explica cómo darlo y quitarlo, y se puede apagar.

### Usar AURA sin internet

- Descarga opcional del ayudante con progreso, espacio libre y mensajes de fallo recuperables.
- La persona elige «Teléfono y nube» o «Solo en el teléfono» (esta última solo permite abrir aplicaciones).

## Relación con las diez heurísticas

| Heurística | Evidencia en la implementación |
| --- | --- |
| Estado visible | Progreso superior compacto, texto de escucha/procesamiento, anuncios accesibles y resultados visibles/hablados. En Simple: «Estoy leyendo la pantalla…», «Haciendo «…»…» y «Buscando la respuesta…». |
| Lenguaje familiar | Frases de acción breves, petición en lenguaje natural e instrucciones para activar la ayuda. En Simple las tarjetas usan palabras de todos los días, no el nombre del botón. |
| Control y libertad | Corrección de peticiones, cancelación explícita y salida de emergencia que detiene la tarea. Cancelar no deshace acciones previas. En Simple: «Ver la app normal» y «Regresar». |
| Consistencia | Una sola paleta (`AuraPalette`) para Compose y ventanas flotantes, en claro y oscuro. Verde = Confirmar/Continuar y rojo = Cancelar en todas las decisiones. Glosario único en `AuraTexts`: "petición" (lo que dices), "tarea" (lo que hace AURA), "AURA" (nunca "el asistente"). En el modo Simple se usa otra paleta y los botones de confirmación no son verde/rojo: es una inconsistencia entre modos, pendiente de revisar. |
| Prevención de errores | Confirmación final, comprobación de pantalla, validación de controles y protección adicional para acciones sensibles. En Simple toda tarjeta exige un botón real de la pantalla. El agente pregunta antes de inventar un texto, una hora o un número. |
| Reconocer antes que recordar | Ejemplos visibles, transcripción, estado de permisos y resumen antes de confirmar. En Simple las opciones están a la vista y, en Guiado, se dicen en voz alta. |
| Flexibilidad y eficiencia | Voz/escritura, ejemplos ejecutables, preferencias persistentes y modo turbo opcional. Tres grados de simplificación, respuesta por voz y respuestas sugeridas. |
| Diseño minimalista | Barra de estado compacta con Cancelar, mensajes cortos y secciones de ayuda/configuración separadas del inicio. Simple muestra como máximo 5 opciones y 3 datos. |
| Recuperación de errores | Avisos temporales y corrección de la petición conservada. Una operación final incierta no se repite automáticamente. Si no se puede simplificar, Simple lo dice y deja usar la app normal. |
| Ayuda y documentación | Ayuda dentro de la aplicación con preparación, ejemplos, cancelación, fallos, privacidad y límites. Las secciones de modo Simple, respuestas y uso sin internet explican qué hacen y qué datos salen del teléfono. |

Esta relación documenta decisiones implementadas; no certifica cumplimiento completo ni sustituye pruebas con personas mayores.

## Validación automática

**4 de diciembre de 2026**, tras integrar las dos versiones del modo Simple: 530 pruebas de `:app`, 29 de `:spike-gemma` y 26 de `:spike-gestos` sin fallos; Lint sin errores. El modo Simple se probó en emulador antes de esa integración, no después; **no hay prueba en teléfono ni con personas mayores** del modo Simple. Las pruebas pendientes están en `docs/PLAN_MODOS_AURA.md` §16.3.

Lo que sigue es el registro del 14 de octubre.

Se ejecutaron `:app:assembleDebug :app:testDebugUnitTest :app:lintDebug` con JDK 17 y el SDK local: `BUILD SUCCESSFUL`. Resultado: 43 pruebas, sin fallos, errores ni pruebas omitidas. Android Lint: 0 errores y 33 advertencias. Algunas comprobaciones de Compose no se cargan por incompatibilidad con el analizador del AGP configurado; ese resultado no equivale a una revisión completa de accesibilidad. No se alteró la versión de AGP que ya estaba modificada localmente ni se añadieron supresiones o baseline para ocultar errores.

Las pruebas nuevas cubren la revisión explícita, rechazo al cambiar aplicación/destinatario/contenido/control, propagación de cancelación, botones de envío sin texto, modo turbo frente a controles sensibles, prioridad de la aplicación indicada y protección frente a coordenadas que no corresponden al control revisado.

APK: `app/build/outputs/apk/debug/app-debug.apk`. Informe de pruebas: `app/build/reports/tests/testDebugUnitTest/index.html`. Informe de Lint: `app/build/reports/lint-results-debug.html`.

## Límites y prueba manual

La detección de acciones finales utiliza etiquetas, descripciones y recursos accesibles. Un control sin semántica, una aplicación no compatible o una acción expresada de una forma no contemplada puede requerir trabajo adicional. Los destinos solo se muestran si pueden extraerse de controles conocidos; nunca se presentan como verificados si no lo están. La comprobación de finalización general continúa dependiendo de la pantalla y del agente; una revisión previa no prueba por sí sola que un servicio externo completó la operación.

No se ejecutaron envíos, compras ni llamadas reales. En la revisión posterior se instaló el APK actualizado en el teléfono conectado y se inspeccionó visualmente la confirmación superior mediante una vista de prueba sin acciones externas. Una prueba temporal en dispositivo pulsó Cancelar en la propia vista y verificó que el aviso de cancelación desaparecía automáticamente. Se retiraron el ejecutor temporal y su APK de pruebas al terminar. Queda pendiente verificar modo claro/oscuro, letra al 200 %, orientación horizontal, teclado visible y navegación con TalkBack.

Prueba sugerida en teléfono con cuentas de prueba:

1. Activar permisos, negar micrófono y comprobar la alternativa de escritura.
2. Corregir una petición desde un aviso de error; cancelar y comprobar que no empieza la tarea.
3. Pedir un mensaje: revisar destino y contenido; cancelar y comprobar que el borrador permanece sin enviar.
4. Repetir confirmando una sola vez; comprobar el resultado directamente en la aplicación.
5. Cambiar de chat o modificar el borrador durante una revisión: la aprobación anterior debe dejar de servir.
6. Activar turbo: se omiten revisiones habituales, pero se mantiene la revisión de un control sensible de prueba.
7. Probar cancelación mientras responde el modelo y el desbloqueo de emergencia: no debe continuar la tarea.
8. Cambiar mensajería preferida; comprobar que una petición explícita en otra app respeta esa elección.
9. Probar las esperas de voz, la lectura de resultados y la persistencia de preferencias tras cerrar AURA.
10. Revisar progreso superior, Cancelar y confirmaciones con letra ampliada, pantalla pequeña y TalkBack.


## Historial de ajustes

Registro cronológico; algunas medidas descritas aquí se retiraron después.

## Ajuste de interfaz tras revisión del usuario

Se sustituyó la confirmación de pantalla completa por una pregunta superior y dos botones grandes, verde y rojo. La ventana solo ocupa la tarjeta; el resto de la aplicación queda visible e interactivo. Si se modifica el borrador o el destino, la aprobación se invalida mediante las comprobaciones de pantalla existentes. Con letra ampliada los botones se apilan y la tarjeta puede desplazarse, con una altura máxima del 55 % de la pantalla. Se eliminó la revisión inicial automática y se corrigieron los avisos de cancelación para que desaparezcan solos.

## Corrección de selección de destinatarios (retirada posteriormente)

La instrucción al modelo de verificar el nombre no constituía una validación del ejecutor. Se añadió `MessagingRecipientGuard`: conserva el destinatario solicitado, rechaza filas que no coinciden, distingue encabezados de conversación frente a nombres en listas y bloquea escritura/envío si el chat no coincide. La comprobación también se realiza inmediatamente antes de ejecutar y se mantiene con modo turbo. La confirmación no permite autorizar una discrepancia de contacto.

Las consultas de búsqueda solo pueden escribir el nombre solicitado; no pueden colocar el cuerpo del mensaje en el buscador. Se conservan los nodos de nombres dentro de las filas de contactos al serializar la pantalla. El contexto enviado al modelo identifica expresamente el destinatario solicitado y el encabezado observado. Los nombres repetidos requieren una aclaración; no se selecciona el primero por posición.

Las aclaraciones del contenido conservan el destinatario original. Solo una pregunta específica sobre destinatario admite sustituirlo con la respuesta del usuario. Cuando una expresión no se interpreta con seguridad o el encabezado de una aplicación no es reconocible, se pide aclaración en lugar de escribir en un chat supuesto. La comparación permite acentos y decoración con emojis; no supone que un nombre parcial corresponda a un nombre completo distinto.

Se añadieron pruebas del ejecutor con un modelo simulado que propone escribir/enviar a un chat equivocado, con y sin turbo; ninguna acción física se ejecuta en ese caso. Otra prueba propone tocar el primer resultado incorrecto y luego el correcto: el primero se rechaza y el flujo puede continuar hacia el destinatario solicitado. No se hicieron envíos reales durante estas pruebas.

Validación de esta corrección: compilación y Lint correctos (0 errores, 33 advertencias); 58 pruebas aprobadas, 0 fallos, 0 errores y 0 omitidas. APK actualizado instalado en el teléfono conectado. La frase concreta del fallo reportado sigue pendiente de recibir, por lo que las pruebas reproducen el comportamiento de escoger un destinatario incorrecto mediante respuestas simuladas del modelo; no se afirma una tasa de éxito medida con contactos reales.

## Registro de TikTok: interferencia del bloqueo con sus propios gestos

En el registro aportado, TikTok se abre correctamente a las 20:01:36; la escritura falla a las 20:01:43. A las 20:01:47 se inyecta un toque en (967,165), el propio TouchLock registra ese toque y se desbloquea antes de que termine el gesto. Es consistente con el gesto alcanzando el botón Cancelar superior de AURA, en lugar del control de búsqueda de TikTok. Cambiar FLAG_NOT_TOUCHABLE e inyectar inmediatamente dejaba una carrera con WindowManager.

Se retira temporalmente la ventana de bloqueo para gestos por coordenadas y se espera su retirada antes de inyectarlos. Los controles de cancelación/emergencia ignoran los eventos durante un gesto sintético. El ejecutor espera el callback de finalización, restaura el bloqueo al terminar, cancelar o agotar la espera y no considera suficiente que Android haya aceptado el gesto.

Si la escritura falla, se informa al modelo y se impide pulsar Buscar/Enviar con el campo sin rellenar. Se añadieron registros sin contenido del usuario para distinguir rechazo de ACTION_SET_TEXT de cambios de identidad del campo. El registro original no permite determinar cuál causó ese fallo de escritura. Se evita llamar a TTS.stop antes de completar la inicialización.

Por instrucción expresa del usuario se omitieron las pruebas y Lint en esta corrección. Solo se compiló `:app:assembleDebug` (correctamente) y se instaló el APK actualizado en el teléfono conectado. No se realizó una ejecución real de la búsqueda para verificar el resultado.


## Retirada de la verificación de destinatarios a petición del usuario

Se eliminó MessagingRecipientGuard y sus bloqueos antes de buscar, escribir y enviar; también se retiraron el análisis rígido de nombres, el requisito de coincidencia exacta y el flujo separado de aclaración del destinatario. El agente vuelve a decidir la navegación a partir de la petición y la pantalla. El nombre visible del chat solo se utiliza como contexto y para el texto de la confirmación final; no bloquea la ejecución. Se conserva la confirmación verde/roja, la barra de estado desplazada y translúcida y la corrección de gestos que tocaban el propio bloqueo. Se omiten pruebas por instrucción del usuario; se compila el APK para instalarlo.

## Consistencia visual y de lenguaje

- `presentation/theme/Color.kt` define `AuraPalette`, la única fuente de color. `AuraTheme` (Compose), `ConserjeOverlayService` y `TouchLockManager` (Views) la usan; se eliminaron los `Color.rgb` sueltos. El panel de petición y la burbuja siguen el modo claro/oscuro con los mismos valores que la app.
- Decisiones: Confirmar/Continuar en verde y Cancelar en rojo, tanto en la confirmación final como en la ventana para corregir la petición o elegir aplicación, y en el diálogo de modo turbo. Se retiraron "Confirmar acción" (azul) y "Cancelar y revisar en la app".
- `presentation/AuraTexts.kt` reúne los textos compartidos y el glosario. Se corrigieron mensajes que decían "instrucción", "el asistente" u "objetivo", el botón "Revisar petición" (que enviaba directamente) pasa a "Enviar petición" y los estados en curso usan "…".
- "Ayuda en tus aplicaciones" designa solo el permiso de accesibilidad; el botón pasa a "Administrar Ayuda en tus aplicaciones" para no confundirlo con la pantalla de Ayuda.
- Se eliminó `ConserjeBottomSheet.kt`, una versión Compose del panel que no se usaba.
