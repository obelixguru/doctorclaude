package com.drclaude.ui

// The words of the assistant, the emergency window and the child's place. Apart from Strings, which is at the
// limit of what one constructor can take.

data class ChatStrings(
    val entry: String,
    val title: String,
    val hint: String,
    val emptyTitle: String,
    val ideas: List<String>,
    val thinking: String,
    val thinkingDeep: String,
    val thinkMore: String,
    val deepBadge: String,
    val noAnswer: String,
    val dayFull: String,
    val retry: String,
    val newTalk: String,
    val newTalkYes: String,
    val note: String,
    val emergency: String,
)

private val ChatFr = ChatStrings(
    entry = "Pose-moi une question…",
    title = "Questions",
    hint = "Ta question",
    emptyTitle = "Demande ce que tu veux",
    ideas = listOf("Pourquoi le ciel est bleu ?", "Explique-moi les fractions", "Une idée d'exposé facile"),
    thinking = "J'écris…",
    thinkingDeep = "Je réfléchis bien…",
    thinkMore = "Réfléchis plus",
    deepBadge = "Réflexion longue",
    noAnswer = "Pas de réponse.",
    dayFull = "C'est tout pour aujourd'hui. Reviens demain.",
    retry = "Réessayer",
    newTalk = "Nouvelle discussion ?",
    newTalkYes = "Oui",
    note = "L'IA peut se tromper.",
    emergency = "Numéros d'urgence",
)

private val ChatEs = ChatStrings(
    entry = "Hazme una pregunta…",
    title = "Preguntas",
    hint = "Tu pregunta",
    emptyTitle = "Pregunta lo que quieras",
    ideas = listOf("¿Por qué el cielo es azul?", "Explícame las fracciones", "Una idea fácil para un trabajo"),
    thinking = "Escribiendo…",
    thinkingDeep = "Pensando a fondo…",
    thinkMore = "Piénsalo más",
    deepBadge = "Pensado a fondo",
    noAnswer = "Sin respuesta.",
    dayFull = "Es todo por hoy. Vuelve mañana.",
    retry = "Reintentar",
    newTalk = "¿Nueva conversación?",
    newTalkYes = "Sí",
    note = "La IA puede equivocarse.",
    emergency = "Números de emergencia",
)

fun chatStringsFor(lang: Lang): ChatStrings = if (lang == Lang.ES) ChatEs else ChatFr

data class EmergencyStrings(
    val title: String,
    val row: String,
    val all: String,
    val relatives: String,
    val addRelative: String,
    val name: String,
    val number: String,
    val save: String,
    val close: String,
    /** Android opens the keypad for these, with the number already typed. */
    val greenButton: String,
)

private val EmergencyFr = EmergencyStrings(
    title = "Urgences", row = "Urgences", all = "Ambulance, pompiers, police",
    relatives = "Proches", addRelative = "Ajouter un proche", name = "Nom", number = "Numéro", save = "Ajouter", close = "Fermer",
    greenButton = "puis le bouton vert",
)

private val EmergencyEs = EmergencyStrings(
    title = "Emergencias", row = "Emergencias", all = "Ambulancia, bomberos, policía",
    relatives = "Familia", addRelative = "Añadir a alguien", name = "Nombre", number = "Número", save = "Añadir", close = "Cerrar",
    greenButton = "y luego el botón verde",
)

fun emergencyStringsFor(lang: Lang): EmergencyStrings = if (lang == Lang.ES) EmergencyEs else EmergencyFr

data class PlaceStrings(
    // The child's phone
    val childTitle: String,
    val childOn: String,
    val childOff: String,
    val childGpsOff: String,
    val childAllow: String,
    val childTurnOn: String,
    val askTitle: String,
    val askText: String,
    val askOk: String,
    val later: String,
    // The parent's phone
    val parentRow: String,
    val parentRowSub: String,
    val title: String,
    val none: String,
    val notRead: String,
    val justNow: String,
    val minutesFmt: String,
    val hoursFmt: String,
    val daysFmt: String,
    val precisionFmt: String,
    val route: String,
    val noPermission: String,
    val gpsOff: String,
    val silentFmt: String,
    val waiting: String,
)

private val PlaceFr = PlaceStrings(
    childTitle = "Ma position",
    childOn = "Tes parents voient où tu es.",
    childOff = "Tes parents ne voient pas où tu es.",
    childGpsOff = "La localisation du téléphone est éteinte.",
    childAllow = "Autoriser",
    childTurnOn = "Allumer",
    askTitle = "Ta position pour tes parents",
    askText = "Ils verront où est ce téléphone.\n\nAndroid va te demander : choisis **Toujours autoriser**.",
    askOk = "D'accord",
    later = "Plus tard",
    parentRow = "Où est mon enfant ?",
    parentRowSub = "Sa position sur la carte",
    title = "Position",
    none = "Pas encore de position.\n\nSur le téléphone de ton enfant : mets l'appli à jour, ouvre-la, puis choisis « Toujours autoriser ».",
    notRead = "Position non reçue. Nouvel essai…",
    justNow = "à l'instant",
    minutesFmt = "il y a %d min",
    hoursFmt = "il y a %d h",
    daysFmt = "il y a %d j",
    precisionFmt = "à %d m près",
    route = "Itinéraire",
    noPermission = "Son téléphone ne partage pas sa position : choisis « Toujours autoriser » dessus.",
    gpsOff = "La localisation est éteinte sur son téléphone.",
    silentFmt = "Son téléphone ne répond plus (%s).",
    waiting = "Je cherche…",
)

private val PlaceEs = PlaceStrings(
    childTitle = "Mi ubicación",
    childOn = "Tus padres ven dónde estás.",
    childOff = "Tus padres no ven dónde estás.",
    childGpsOff = "La ubicación del teléfono está apagada.",
    childAllow = "Permitir",
    childTurnOn = "Encender",
    askTitle = "Tu ubicación para tus padres",
    askText = "Verán dónde está este teléfono.\n\nAndroid te lo va a preguntar: elige **Permitir siempre**.",
    askOk = "De acuerdo",
    later = "Más tarde",
    parentRow = "¿Dónde está mi hijo?",
    parentRowSub = "Su ubicación en el mapa",
    title = "Ubicación",
    none = "Todavía no hay ubicación.\n\nEn el teléfono de tu hijo: actualiza la app, ábrela y elige « Permitir siempre ».",
    notRead = "Ubicación no recibida. Reintentando…",
    justNow = "ahora mismo",
    minutesFmt = "hace %d min",
    hoursFmt = "hace %d h",
    daysFmt = "hace %d d",
    precisionFmt = "con %d m de margen",
    route = "Cómo llegar",
    noPermission = "Su teléfono no comparte la ubicación: elige « Permitir siempre » en él.",
    gpsOff = "La ubicación está apagada en su teléfono.",
    silentFmt = "Su teléfono ya no responde (%s).",
    waiting = "Buscando…",
)

fun placeStringsFor(lang: Lang): PlaceStrings = if (lang == Lang.ES) PlaceEs else PlaceFr

/** "à l'instant", "il y a 12 min", "il y a 3 h", "il y a 2 j". */
internal fun agoText(ms: Long, ps: PlaceStrings): String {
    val min = (ms / 60_000L).coerceAtLeast(0)
    return when {
        min < 2 -> ps.justNow
        min < 60 -> ps.minutesFmt.format(min)
        min < 48 * 60 -> ps.hoursFmt.format(min / 60)
        else -> ps.daysFmt.format(min / 1440)
    }
}
