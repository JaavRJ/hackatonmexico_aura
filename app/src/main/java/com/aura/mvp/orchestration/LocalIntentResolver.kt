package com.aura.mvp.orchestration

import com.aura.mvp.orchestration.agent.AgentAction
import com.aura.mvp.orchestration.agent.SystemSetting

internal object LocalIntentResolver {
    fun resolve(goal: String): AgentAction? {
        val clean = goal.trim().lowercase()
            .replace("á", "a").replace("é", "e").replace("í", "i").replace("ó", "o").replace("ú", "u")

        // 1. Pantalla principal / Atrás
        if (clean in listOf("inicio", "ir al inicio", "ve al inicio", "ir a inicio", "vete al inicio", "pantalla principal", "home", "ir a la pantalla principal", "vete al home")) {
            return AgentAction.GoHome
        }
        if (clean in listOf("atras", "regresar", "volver", "ve atras", "dale atras")) {
            return AgentAction.GoBack
        }

        // 2. Notificaciones / Ajustes rápidos
        if (clean in listOf("notificaciones", "abre notificaciones", "abrir notificaciones", "abre las notificaciones", "baja las notificaciones", "panel de notificaciones")) {
            return AgentAction.OpenNotifications
        }
        if (clean in listOf("ajustes rapidos", "abre ajustes rapidos", "abrir ajustes rapidos", "panel rapido")) {
            return AgentAction.OpenQuickSettings
        }

        // Only standalone flashlight commands; compound requests need the navigation loop.
        val torch = Regex("^(enciende|prende|activa|apaga|desactiva) (?:la )?(linterna|antorcha|luz)$").matchEntire(clean)
        if (torch != null) {
            return AgentAction.ToggleSystemSetting(SystemSetting.FLASHLIGHT,
                torch.groupValues[1] in listOf("enciende", "prende", "activa"))
        }

        // 4. Nombre directo de aplicación (ej: "whatsapp", "youtube", "la camara")
        val directApps = setOf(
            "whatsapp", "whats", "wasap", "guasap", "facebook", "feis", "face",
            "instagram", "insta", "youtube", "yutu", "yutub", "tiktok", "spotify",
            "netflix", "uber", "didi", "mercado libre", "mercadolibre", "amazon",
            "gmail", "correo", "maps", "google maps", "google photos", "google fotos",
            "photos", "fotos", "galeria", "chrome",
            "calculadora", "camara", "ajustes", "configuracion", "telefono", "reloj", "contactos"
        )
        val candidateWithoutArticle = clean
            .replace(Regex("^(el|la|los|las|un|una|mi)\\s+"), "")
            .replace(Regex("^(app|aplicacion|programa)\\s+(de\\s+)?"), "")
            .trim()

        if (candidateWithoutArticle in directApps) {
            return AgentAction.DiagnoseAndLaunchApp(appName = candidateWithoutArticle)
        }

        // 5. Apertura directa con verbos ("abre whatsapp", "abrir facebook", "pon youtube", "entra a ajustes", etc.)
        val openMatch = Regex("^(abre|abrir|pon|poner|inicia|iniciar|lanza|lanzar|entra a|entrar a|open|launch)\\s+(el\\s+|la\\s+|los\\s+|las\\s+|mi\\s+)?(app\\s+de\\s+|aplicacion\\s+de\\s+)?([a-z0-9_\\s]+)$")
            .find(clean)

        if (openMatch != null) {
            val rawTarget = openMatch.groupValues[4].trim()
            // Evitamos falsos positivos para comandos compuestos (ej: "abre whatsapp y escribe hola")
            val isContentVerb = openMatch.groupValues[1] in listOf("pon", "poner")
            if ((!isContentVerb || rawTarget in directApps) && !rawTarget.contains(" y ") && !rawTarget.contains(" para ") && !rawTarget.contains(" pero ") && rawTarget.split(" ").size <= 3) {
                return AgentAction.DiagnoseAndLaunchApp(appName = rawTarget)
            }
        }

        return null
    }
}
