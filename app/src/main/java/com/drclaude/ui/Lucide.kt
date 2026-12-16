package com.drclaude.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

// The icons of the challenge and the quiz: one family, one stroke, no emoji. They are the ones of Lucide
// (https://lucide.dev, v0.487.0), used under the ISC License:
//
//   Copyright (c) for portions of Lucide are held by Cole Bemis 2013-2022 as part of Feather (MIT).
//   All other copyright (c) for Lucide are held by Lucide Contributors 2022.
//   Permission to use, copy, modify, and/or distribute this software for any purpose with or without fee is
//   hereby granted, provided that the above copyright notice and this permission notice appear in all copies.
//   THE SOFTWARE IS PROVIDED "AS IS" AND THE AUTHOR DISCLAIMS ALL WARRANTIES WITH REGARD TO THIS SOFTWARE
//   INCLUDING ALL IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS. IN NO EVENT SHALL THE AUTHOR BE LIABLE
//   FOR ANY SPECIAL, DIRECT, INDIRECT, OR CONSEQUENTIAL DAMAGES OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS
//   OF USE, DATA OR PROFITS, WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION, ARISING
//   OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THIS SOFTWARE.

/** A 24 × 24 drawing in strokes of 2, round ends; the colour comes from the Icon's tint. */
private fun outline(name: String, vararg paths: String): Lazy<ImageVector> = lazy(LazyThreadSafetyMode.NONE) {
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (p in paths) addPath(
            addPathNodes(p), stroke = SolidColor(Color.Black), strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }.build()
}

internal object Lucide {
    val Activity by outline(
        "activity",
        "M22 12h-2.48a2 2 0 0 0-1.93 1.46l-2.35 8.36a.25.25 0 0 1-.48 0L9.24 2.18a.25.25 0 0 0-.48 0l-2.35 8.36A2 2 0 0 1 4.49 12H2",
    )
    val Syringe by outline(
        "syringe",
        "m18 2 4 4",
        "m17 7 3-3",
        "M19 9 8.7 19.3c-1 1-2.5 1-3.4 0l-.6-.6c-1-1-1-2.5 0-3.4L15 5",
        "m9 11 4 4",
        "m5 19-3 3",
        "m14 4 6 6",
    )
    val Utensils by outline(
        "utensils",
        "M3 2v7c0 1.1.9 2 2 2h4a2 2 0 0 0 2-2V2",
        "M7 2v20",
        "M21 15V2a5 5 0 0 0-5 5v6c0 1.1.9 2 2 2h3Zm0 0v7",
    )
    val Dumbbell by outline(
        "dumbbell",
        "M14.4 14.4 9.6 9.6",
        "M18.657 21.485a2 2 0 1 1-2.829-2.828l-1.767 1.768a2 2 0 1 1-2.829-2.829l6.364-6.364a2 2 0 1 1 2.829 2.829l-1.768 1.767a2 2 0 1 1 2.828 2.829z",
        "m21.5 21.5-1.4-1.4",
        "M3.9 3.9 2.5 2.5",
        "M6.404 12.768a2 2 0 1 1-2.829-2.829l1.768-1.767a2 2 0 1 1-2.828-2.829l2.828-2.828a2 2 0 1 1 2.829 2.828l1.767-1.768a2 2 0 1 1 2.829 2.829z",
    )
    val GraduationCap by outline(
        "graduation-cap",
        "M21.42 10.922a1 1 0 0 0-.019-1.838L12.83 5.18a2 2 0 0 0-1.66 0L2.6 9.08a1 1 0 0 0 0 1.832l8.57 3.908a2 2 0 0 0 1.66 0z",
        "M22 10v6",
        "M6 12.5V16a6 3 0 0 0 12 0v-3.5",
    )
    val Calculator by outline(
        "calculator",
        "M6 2h12a2 2 0 0 1 2 2v16a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-16a2 2 0 0 1 2 -2Z",
        "M8 6L16 6",
        "M16 14L16 18",
        "M16 10h.01",
        "M12 10h.01",
        "M8 10h.01",
        "M12 14h.01",
        "M8 14h.01",
        "M12 18h.01",
        "M8 18h.01",
    )
    val Microscope by outline(
        "microscope",
        "M6 18h8",
        "M3 22h18",
        "M14 22a7 7 0 1 0 0-14h-1",
        "M9 14h2",
        "M9 12a2 2 0 0 1-2-2V6h6v4a2 2 0 0 1-2 2Z",
        "M12 6V3a1 1 0 0 0-1-1H9a1 1 0 0 0-1 1v3",
    )
    val Landmark by outline(
        "landmark",
        "M3 22L21 22",
        "M6 18L6 11",
        "M10 18L10 11",
        "M14 18L14 11",
        "M18 18L18 11",
        "M12 2L20 7L4 7Z",
    )
    val BookOpen by outline(
        "book-open",
        "M12 7v14",
        "M3 18a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h5a4 4 0 0 1 4 4 4 4 0 0 1 4-4h5a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1h-6a3 3 0 0 0-3 3 3 3 0 0 0-3-3z",
    )
    val Citrus by outline(
        "citrus",
        "M21.66 17.67a1.08 1.08 0 0 1-.04 1.6A12 12 0 0 1 4.73 2.38a1.1 1.1 0 0 1 1.61-.04z",
        "M19.65 15.66A8 8 0 0 1 8.35 4.34",
        "m14 10-5.5 5.5",
        "M14 17.85V10H6.15",
    )
    val Languages by outline(
        "languages",
        "m5 8 6 6",
        "m4 14 6-6 2-3",
        "M2 5h12",
        "M7 2h1",
        "m22 22-5-10-5 10",
        "M14 18h6",
    )
    val Shell by outline(
        "shell",
        "M14 11a2 2 0 1 1-4 0 4 4 0 0 1 8 0 6 6 0 0 1-12 0 8 8 0 0 1 16 0 10 10 0 1 1-20 0 11.93 11.93 0 0 1 2.42-7.22 2 2 0 1 1 3.16 2.44",
    )
    val Flower by outline(
        "flower-2",
        "M12 5a3 3 0 1 1 3 3m-3-3a3 3 0 1 0-3 3m3-3v1M9 8a3 3 0 1 0 3 3M9 8h1m5 0a3 3 0 1 1-3 3m3-3h-1m-2 3v-1",
        "M10 8a2 2 0 1 0 4 0a2 2 0 1 0 -4 0",
        "M12 10v12",
        "M12 22c4.2 0 7-1.667 7-5-4.2 0-7 1.667-7 5Z",
        "M12 22c-4.2 0-7-1.667-7-5 4.2 0 7 1.667 7 5Z",
    )
    val Mountain by outline(
        "mountain",
        "m8 3 4 8 5-5 5 15H2L8 3z",
    )
    val Sunrise by outline(
        "sunrise",
        "M12 2v8",
        "m4.93 10.93 1.41 1.41",
        "M2 18h2",
        "M20 18h2",
        "m19.07 10.93-1.41 1.41",
        "M22 22H2",
        "m8 6 4-4 4 4",
        "M16 18a4 4 0 0 0-8 0",
    )
    val Moon by outline(
        "moon",
        "M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z",
    )
    val TrendingUp by outline(
        "trending-up",
        "M22 7L13.5 15.5L8.5 10.5L2 17",
        "M16 7L22 7L22 13",
    )
    val Candy by outline(
        "candy",
        "M10 7v10.9",
        "M14 6.1V17",
        "M16 7V3a1 1 0 0 1 1.707-.707 2.5 2.5 0 0 0 2.152.717 1 1 0 0 1 1.131 1.131 2.5 2.5 0 0 0 .717 2.152A1 1 0 0 1 21 8h-4",
        "M16.536 7.465a5 5 0 0 0-7.072 0l-2 2a5 5 0 0 0 0 7.07 5 5 0 0 0 7.072 0l2-2a5 5 0 0 0 0-7.07",
        "M8 17v4a1 1 0 0 1-1.707.707 2.5 2.5 0 0 0-2.152-.717 1 1 0 0 1-1.131-1.131 2.5 2.5 0 0 0-.717-2.152A1 1 0 0 1 3 16h4",
    )
    val Apple by outline(
        "apple",
        "M12 20.94c1.5 0 2.75 1.06 4 1.06 3 0 6-8 6-12.22A4.91 4.91 0 0 0 17 5c-2.22 0-4 1.44-5 2-1-.56-2.78-2-5-2a4.9 4.9 0 0 0-5 4.78C2 14 5 22 8 22c1.25 0 2.5-1.06 4-1.06Z",
        "M10 2c1 .5 2 2 2 5",
    )
    val Stop by outline(
        "octagon-x",
        "m15 9-6 6",
        "M2.586 16.726A2 2 0 0 1 2 15.312V8.688a2 2 0 0 1 .586-1.414l4.688-4.688A2 2 0 0 1 8.688 2h6.624a2 2 0 0 1 1.414.586l4.688 4.688A2 2 0 0 1 22 8.688v6.624a2 2 0 0 1-.586 1.414l-4.688 4.688a2 2 0 0 1-1.414.586H8.688a2 2 0 0 1-1.414-.586z",
        "m9 9 6 6",
    )
    val Star by outline(
        "star",
        "M11.525 2.295a.53.53 0 0 1 .95 0l2.31 4.679a2.123 2.123 0 0 0 1.595 1.16l5.166.756a.53.53 0 0 1 .294.904l-3.736 3.638a2.123 2.123 0 0 0-.611 1.878l.882 5.14a.53.53 0 0 1-.771.56l-4.618-2.428a2.122 2.122 0 0 0-1.973 0L6.396 21.01a.53.53 0 0 1-.77-.56l.881-5.139a2.122 2.122 0 0 0-.611-1.879L2.16 9.795a.53.53 0 0 1 .294-.906l5.165-.755a2.122 2.122 0 0 0 1.597-1.16z",
    )
    val Lock by outline(
        "lock",
        "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-7a2 2 0 0 1 2 -2Z",
        "M7 11V7a5 5 0 0 1 10 0v4",
    )
    val CircleCheck by outline(
        "circle-check",
        "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0",
        "m9 12 2 2 4-4",
    )
    val Hourglass by outline(
        "hourglass",
        "M5 22h14",
        "M5 2h14",
        "M17 22v-4.172a2 2 0 0 0-.586-1.414L12 12l-4.414 4.414A2 2 0 0 0 7 17.828V22",
        "M7 2v4.172a2 2 0 0 0 .586 1.414L12 12l4.414-4.414A2 2 0 0 0 17 6.172V2",
    )
    val Lightbulb by outline(
        "lightbulb",
        "M15 14c.2-1 .7-1.7 1.5-2.5 1-.9 1.5-2.2 1.5-3.5A6 6 0 0 0 6 8c0 1 .2 2.2 1.5 3.5.7.7 1.3 1.5 1.5 2.5",
        "M9 18h6",
        "M10 22h4",
    )
    val Lesson by outline(
        "book-open-text",
        "M12 7v14",
        "M16 12h2",
        "M16 8h2",
        "M3 18a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h5a4 4 0 0 1 4 4 4 4 0 0 1 4-4h5a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1h-6a3 3 0 0 0-3 3 3 3 0 0 0-3-3z",
        "M6 12h2",
        "M6 8h2",
    )
    val Again by outline(
        "refresh-cw",
        "M3 12a9 9 0 0 1 9-9 9.75 9.75 0 0 1 6.74 2.74L21 8",
        "M21 3v5h-5",
        "M21 12a9 9 0 0 1-9 9 9.75 9.75 0 0 1-6.74-2.74L3 16",
        "M8 16H3v5",
    )
    val Trophy by outline(
        "trophy",
        "M6 9H4.5a2.5 2.5 0 0 1 0-5H6",
        "M18 9h1.5a2.5 2.5 0 0 0 0-5H18",
        "M4 22h16",
        "M10 14.66V17c0 .55-.47.98-.97 1.21C7.85 18.75 7 20.24 7 22",
        "M14 14.66V17c0 .55.47.98.97 1.21C16.15 18.75 17 20.24 17 22",
        "M18 2H6v7a6 6 0 0 0 12 0V2Z",
    )
    val ThumbsUp by outline(
        "thumbs-up",
        "M7 10v12",
        "M15 5.88 14 10h5.83a2 2 0 0 1 1.92 2.56l-2.33 8A2 2 0 0 1 17.5 22H4a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2h2.76a2 2 0 0 0 1.79-1.11L12 2a3.13 3.13 0 0 1 3 3.88Z",
    )
    val Clock by outline(
        "clock",
        "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0",
        "M12 6L12 12L16 14",
    )
    val Info by outline(
        "info",
        "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0",
        "M12 16v-4",
        "M12 8h.01",
    )
    val Sparkles by outline(
        "sparkles",
        "M9.937 15.5A2 2 0 0 0 8.5 14.063l-6.135-1.582a.5.5 0 0 1 0-.962L8.5 9.936A2 2 0 0 0 9.937 8.5l1.582-6.135a.5.5 0 0 1 .963 0L14.063 8.5A2 2 0 0 0 15.5 9.937l6.135 1.581a.5.5 0 0 1 0 .964L15.5 14.063a2 2 0 0 0-1.437 1.437l-1.582 6.135a.5.5 0 0 1-.963 0z",
        "M20 3v4",
        "M22 5h-4",
        "M4 17v2",
        "M5 18H3",
    )
    val Check by outline(
        "check",
        "M20 6 9 17l-5-5",
    )
    val ChevronRight by outline(
        "chevron-right",
        "m9 18 6-6-6-6",
    )
    val ChevronUp by outline(
        "chevron-up",
        "m18 15-6-6-6 6",
    )
    val ChevronDown by outline(
        "chevron-down",
        "m6 9 6 6 6-6",
    )
    val CalendarCheck by outline(
        "calendar-check",
        "M8 2v4",
        "M16 2v4",
        "M5 4h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z",
        "M3 10h18",
        "m9 16 2 2 4-4",
    )
    val Calendar by outline(
        "calendar-days",
        "M8 2v4",
        "M16 2v4",
        "M5 4h14a2 2 0 0 1 2 2v14a2 2 0 0 1 -2 2h-14a2 2 0 0 1 -2 -2v-14a2 2 0 0 1 2 -2Z",
        "M3 10h18",
        "M8 14h.01",
        "M12 14h.01",
        "M16 14h.01",
        "M8 18h.01",
        "M12 18h.01",
        "M16 18h.01",
    )
    val Close by outline(
        "x",
        "M18 6 6 18",
        "m6 6 12 12",
    )
    val Chat by outline(
        "message-circle",
        "M7.9 20A9 9 0 1 0 4 16.1L2 22Z",
    )
    val ArrowUp by outline(
        "arrow-up",
        "m5 12 7-7 7 7",
        "M12 19V5",
    )
    val NewChat by outline(
        "square-pen",
        "M12 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7",
        "M18.375 2.625a1 1 0 0 1 3 3l-9.013 9.014a2 2 0 0 1-.853.505l-2.873.84a.5.5 0 0 1-.62-.62l.84-2.873a2 2 0 0 1 .506-.852z",
    )
    val Brain by outline(
        "brain",
        "M12 5a3 3 0 1 0-5.997.125 4 4 0 0 0-2.526 5.77 4 4 0 0 0 .556 6.588A4 4 0 1 0 12 18Z",
        "M12 5a3 3 0 1 1 5.997.125 4 4 0 0 1 2.526 5.77 4 4 0 0 1-.556 6.588A4 4 0 1 1 12 18Z",
        "M15 13a4.5 4.5 0 0 1-3-4 4.5 4.5 0 0 1-3 4",
        "M17.599 6.5a3 3 0 0 0 .399-1.375",
        "M6.003 5.125A3 3 0 0 0 6.401 6.5",
        "M3.477 10.896a4 4 0 0 1 .585-.396",
        "M19.938 10.5a4 4 0 0 1 .585.396",
        "M6 18a4 4 0 0 1-1.967-.516",
        "M19.967 17.484A4 4 0 0 1 18 18",
    )
    val MapPin by outline(
        "map-pin",
        "M20 10c0 4.993-5.539 10.193-7.399 11.799a1 1 0 0 1-1.202 0C9.539 20.193 4 14.993 4 10a8 8 0 0 1 16 0",
        "M12 7a3 3 0 1 0 0 6a3 3 0 1 0 0 -6Z",
    )
    val Locate by outline(
        "locate-fixed",
        "M2 12h3",
        "M19 12h3",
        "M12 2v3",
        "M12 19v3",
        "M12 5a7 7 0 1 0 0 14a7 7 0 1 0 0 -14Z",
        "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0 -6Z",
    )
    val Route by outline(
        "route",
        "M6 16a3 3 0 1 0 0 6a3 3 0 1 0 0 -6Z",
        "M9 19h8.5a3.5 3.5 0 0 0 0-7h-11a3.5 3.5 0 0 1 0-7H15",
        "M18 2a3 3 0 1 0 0 6a3 3 0 1 0 0 -6Z",
    )
    val Battery by outline(
        "battery-medium",
        "M4 7h12a2 2 0 0 1 2 2v6a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-6a2 2 0 0 1 2 -2Z",
        "M22 11v2",
        "M6 11v2",
        "M10 11v2",
    )
    val Plus by outline(
        "plus",
        "M5 12h14",
        "M12 5v14",
    )
    val Minus by outline(
        "minus",
        "M5 12h14",
    )
    val Bot by outline(
        "bot",
        "M12 8V4H8",
        "M6 8h12a2 2 0 0 1 2 2v8a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-8a2 2 0 0 1 2 -2Z",
        "M2 14h2",
        "M20 14h2",
        "M15 13v2",
        "M9 13v2",
    )
    val CirclePlay by outline(
        "circle-play",
        "M2 12a10 10 0 1 0 20 0a10 10 0 1 0 -20 0",
        "M10 8L16 12L10 16Z",
    )
    val Play by outline(
        "play",
        "M6 3L20 12L6 21Z",
    )
    val Replay by outline(
        "rotate-ccw",
        "M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8",
        "M3 3v5h5",
    )
    val Phone by outline(
        "phone",
        "M22 16.92v3a2 2 0 0 1-2.18 2 19.79 19.79 0 0 1-8.63-3.07 19.5 19.5 0 0 1-6-6 19.79 19.79 0 0 1-3.07-8.67A2 2 0 0 1 4.11 2h3a2 2 0 0 1 2 1.72 12.84 12.84 0 0 0 .7 2.81 2 2 0 0 1-.45 2.11L8.09 9.91a16 16 0 0 0 6 6l1.27-1.27a2 2 0 0 1 2.11-.45 12.84 12.84 0 0 0 2.81.7A2 2 0 0 1 22 16.92z",
    )
}
