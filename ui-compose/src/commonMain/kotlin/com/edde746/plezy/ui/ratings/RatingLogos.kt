package com.edde746.plezy.ui.ratings

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.presentation.ratings.GenericRatingIcon
import com.edde746.plezy.presentation.ratings.InlineRatingBadge
import com.edde746.plezy.presentation.ratings.RatingIcon
import dev.edde746.trackers.TrackerService
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.icons.pathNodes

/**
 * A rating site's logo, a tracker's or a media server's mark beside the score or the service it names
 * ([RatingIcon.TRAKT] and the other trackers draw their service's mark). The rating sites' logos keep their own colours;
 * the marks draw in [tint], the content colour by default, as the brands' SVGs draw in `currentColor` (AniList's "L"
 * stays its blue). Sized by [modifier]; the artwork fits it in its own aspect ([RatingIcon.aspect]).
 */
@Composable
fun RatingLogo(icon: RatingIcon, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    when (icon) {
        RatingIcon.TRAKT -> TintedMark(RatingLogos.Trakt, modifier, tint)
        RatingIcon.SIMKL -> TintedMark(RatingLogos.Simkl, modifier, tint)
        RatingIcon.MAL -> TintedMark(RatingLogos.MyAnimeList, modifier, tint)
        RatingIcon.ANILIST -> TintedMark(RatingLogos.AniList, modifier, tint)
        RatingIcon.IMDB -> Image(RatingLogos.Imdb, contentDescription = null, modifier)
        // TMDB's light teal reads weakly on a light background: on its own navy plate, as TMDB shows it.
        RatingIcon.TMDB -> Image(
            RatingLogos.Tmdb,
            contentDescription = null,
            modifier.background(TmdbNavy, RoundedCornerShape(3.dp)).padding(2.dp),
        )
        RatingIcon.RT_FRESH -> Image(RatingLogos.RtFresh, contentDescription = null, modifier)
        RatingIcon.RT_ROTTEN -> Image(RatingLogos.RtRotten, contentDescription = null, modifier)
        RatingIcon.RT_UPRIGHT -> Image(RatingLogos.RtUpright, contentDescription = null, modifier)
        RatingIcon.RT_SPILLED -> Image(RatingLogos.RtSpilled, contentDescription = null, modifier)
        RatingIcon.METACRITIC -> Image(RatingLogos.Metacritic, contentDescription = null, modifier)
        RatingIcon.LETTERBOXD -> Image(RatingLogos.Letterboxd, contentDescription = null, modifier)
    }
}

/**
 * One score as the ratings strip draws it: its source's logo [mark] tall ([RatingLogo]), or without one a star (a
 * thumbs-up for the audience's), then its value in [style], marks and value in [color]. A detail's strip, a list row.
 */
@Composable
fun RatingBadge(badge: InlineRatingBadge, mark: Dp, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        val icon = badge.icon
        if (icon != null) {
            RatingLogo(icon, Modifier.size(mark * icon.aspect.toFloat(), mark), tint = color)
        } else {
            Icon(if (badge.generic == GenericRatingIcon.AUDIENCE) PlezyIcons.ThumbUp else PlezyIcons.Star, null, Modifier.size(mark), tint = color)
        }
        Text(badge.value, style = style, color = color, maxLines = 1)
    }
}

/** [service]'s mark, [size] square, in the content colour: a rating sheet's row, a Services list's entry. */
@Composable
fun TrackerLogo(service: TrackerService, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    val mark = when (service) {
        TrackerService.TRAKT -> RatingLogos.Trakt
        TrackerService.SIMKL -> RatingLogos.Simkl
        TrackerService.MDBLIST -> RatingLogos.MdbList
        TrackerService.MYANIMELIST -> RatingLogos.MyAnimeList
        TrackerService.ANILIST -> RatingLogos.AniList
    }
    TintedMark(mark, modifier.size(size), LocalContentColor.current)
}

/** [backend]'s mark (Plex's chevron, Jellyfin's, Emby's), [size] square, in [tint]. */
@Composable
fun BackendLogo(backend: BackendKind, modifier: Modifier = Modifier, size: Dp = 16.dp, tint: Color = LocalContentColor.current) {
    TintedMark(RatingLogos.backend(backend), modifier.size(size), tint)
}

@Composable
private fun TintedMark(mark: Mark, modifier: Modifier, tint: Color) {
    Box(modifier) {
        mark.fixed?.let { Image(it, contentDescription = null, Modifier.matchParentSize()) }
        Image(mark.tinted, contentDescription = null, Modifier.matchParentSize(), colorFilter = ColorFilter.tint(tint))
    }
}

/**
 * A mark of the content colour: [tinted], its SVG's `currentColor` paths, drawn tinted over [fixed], the paths of a
 * colour of their own.
 */
internal class Mark(val fixed: ImageVector?, val tinted: ImageVector)

/**
 * The marks as path data from the brands' SVGs, Metacritic's "M" roundel and Letterboxd's three dots from Wikimedia
 * Commons (public domain, below the threshold of originality). Each keeps its SVG's paths, colours and viewBox (an
 * offset viewBox's origin moved to the corner), so its viewport's width over height is the SVG's aspect ratio; an SVG
 * ellipse is drawn as two arcs; Trakt's transparent circle is left out. The marks are their owners' trademarks, shown
 * only to say whose score follows them or which service a row names.
 */
internal object RatingLogos {
    /** IMDb's logo. */
    val Imdb by logo(575f, 289.83f) {
        path(
            0xFFF6C700,
            "M575 24.91C573.44 12.15 563.97 1.98 551.91 0C499.05 0 76.18 0 23.32 0C10.11 2.17 0 14.16 0 28.61" +
                "C0 51.84 0 237.64 0 260.86C0 276.86 12.37 289.83 27.64 289.83C79.63 289.83 495.6 289.83 547.59 289.83" +
                "C561.65 289.83 573.26 278.82 575 264.57C575 216.64 575 48.87 575 24.91Z",
        )
        path(0xFF000000, "M69.35 58.24L114.98 58.24L114.98 233.89L69.35 233.89L69.35 58.24Z")
        path(
            0xFF000000,
            "M201.2 139.15C197.28 112.38 195.1 97.5 194.67 94.53C192.76 80.2 190.94 67.73 189.2 57.09" +
                "C185.25 57.09 165.54 57.09 130.04 57.09L130.04 232.74L170.01 232.74L170.15 116.76L186.97 232.74" +
                "L215.44 232.74L231.39 114.18L231.54 232.74L271.38 232.74L271.38 57.09L211.77 57.09L201.2 139.15Z",
        )
        path(
            0xFF000000,
            "M346.71 93.63C347.21 95.87 347.47 100.95 347.47 108.89C347.47 115.7 347.47 170.18 347.47 176.99" +
                "C347.47 188.68 346.71 195.84 345.2 198.48C343.68 201.12 339.64 202.43 333.09 202.43" +
                "C333.09 190.9 333.09 98.66 333.09 87.13C338.06 87.13 341.45 87.66 343.25 88.7" +
                "C345.05 89.75 346.21 91.39 346.71 93.63ZM367.32 230.95C372.75 229.76 377.31 227.66 381.01 224.67" +
                "C384.7 221.67 387.29 217.52 388.77 212.21C390.26 206.91 391.14 196.38 391.14 180.63" +
                "C391.14 174.47 391.14 125.12 391.14 118.95C391.14 102.33 390.49 91.19 389.48 85.53" +
                "C388.46 79.86 385.93 74.71 381.88 70.09C377.82 65.47 371.9 62.15 364.12 60.13" +
                "C356.33 58.11 343.63 57.09 321.54 57.09C319.27 57.09 307.93 57.09 287.5 57.09L287.5 232.74L342.78 232.74" +
                "C355.52 232.34 363.7 231.75 367.32 230.95Z",
        )
        path(
            0xFF000000,
            "M464.76 204.7C463.92 206.93 460.24 208.06 457.46 208.06C454.74 208.06 452.93 206.98 452.01 204.81" +
                "C451.09 202.65 450.64 197.72 450.64 190C450.64 185.36 450.64 148.22 450.64 143.58" +
                "C450.64 135.58 451.04 130.59 451.85 128.6C452.65 126.63 454.41 125.63 457.13 125.63" +
                "C459.91 125.63 463.64 126.76 464.6 129.03C465.55 131.3 466.03 136.15 466.03 143.58" +
                "C466.03 146.58 466.03 161.58 466.03 188.59C465.74 197.84 465.32 203.21 464.76 204.7ZM406.68 231.21" +
                "L447.76 231.21C449.47 224.5 450.41 220.77 450.6 220.02C454.32 224.52 458.41 227.9 462.9 230.14" +
                "C467.37 232.39 474.06 233.51 479.24 233.51C486.45 233.51 492.67 231.62 497.92 227.83" +
                "C503.16 224.05 506.5 219.57 507.92 214.42C509.34 209.26 510.05 201.42 510.05 190.88" +
                "C510.05 185.95 510.05 146.53 510.05 141.6C510.05 131 509.81 124.08 509.34 120.83" +
                "C508.87 117.58 507.47 114.27 505.14 110.88C502.81 107.49 499.42 104.86 494.98 102.98" +
                "C490.54 101.1 485.3 100.16 479.26 100.16C474.01 100.16 467.29 101.21 462.81 103.28" +
                "C458.34 105.35 454.28 108.49 450.64 112.7C450.64 108.89 450.64 89.85 450.64 55.56L406.68 55.56" +
                "L406.68 231.21Z",
        )
    }

    /** TMDB's logo. */
    val Tmdb by logo(185.04f, 133.4f) {
        path(
            Brush.linearGradient(
                0f to Color(0xFF90CEA1),
                0.56f to Color(0xFF3CBEC9),
                1f to Color(0xFF00B3E5),
                start = Offset(0f, 66.7f),
                end = Offset(185.04f, 66.7f),
            ),
            "M51.06,66.7h0A17.67,17.67,0,0,1,68.73,49h-.1A17.67,17.67,0,0,1,86.3,66.7h0A17.67,17.67,0,0,1,68.63,84.37" +
                "h.1A17.67,17.67,0,0,1,51.06,66.7Zm82.67-31.33h32.9A17.67,17.67,0,0,0,184.3,17.7h0" +
                "A17.67,17.67,0,0,0,166.63,0h-32.9A17.67,17.67,0,0,0,116.06,17.7h0A17.67,17.67,0,0,0,133.73,35.37Z" +
                "m-113,98h63.9A17.67,17.67,0,0,0,102.3,115.7h0A17.67,17.67,0,0,0,84.63,98H20.73" +
                "A17.67,17.67,0,0,0,3.06,115.7h0A17.67,17.67,0,0,0,20.73,133.37Zm83.92-49h6.25L125.5,49h-8.35l-8.9,23.2" +
                "h-.1L99.4,49H90.5Zm32.45,0h7.8V49h-7.8Zm22.2,0h24.95V77.2H167.1V70h15.35V62.8H167.1V56.2h16.25V49h-24Z" +
                "M10.1,35.4h7.8V6.9H28V0H0V6.9H10.1ZM39,35.4h7.8V20.1H61.9V35.4h7.8V0H61.9V13.2H46.75V0H39Zm41.25,0h25" +
                "V28.2H88V21h15.35V13.8H88V7.2h16.25V0h-24Zm-79,49H9V57.25h.1l9,27.15H24l9.3-27.15h.1V84.4h7.8V49H29.45" +
                "l-8.2,23.1h-.1L13,49H1.2Zm112.09,49H126" +
                "a24.59,24.59,0,0,0,7.56-1.15,19.52,19.52,0,0,0,6.35-3.37,16.37,16.37,0,0,0,4.37-5.5" +
                "A16.91,16.91,0,0,0,146,115.8a18.5,18.5,0,0,0-1.68-8.25,15.1,15.1,0,0,0-4.52-5.53" +
                "A18.55,18.55,0,0,0,133.07,99,33.54,33.54,0,0,0,125,98H113.29Zm7.81-28.2h4.6" +
                "a17.43,17.43,0,0,1,4.67.62,11.68,11.68,0,0,1,3.88,1.88,9,9,0,0,1,2.62,3.18,9.87,9.87,0,0,1,1,4.52,11.92," +
                "11.92,0,0,1-1,5.08,8.69,8.69,0,0,1-2.67,3.34,10.87,10.87,0,0,1-4,1.83,21.57,21.57,0,0,1-5,.55" +
                "H121.1Zm36.14,28.2h14.5" +
                "a23.11,23.11,0,0,0,4.73-.5,13.38,13.38,0,0,0,4.27-1.65,9.42,9.42,0,0,0,3.1-3,8.52,8.52,0,0,0,1.2-4.68," +
                "9.16,9.16,0,0,0-.55-3.2,7.79,7.79,0,0,0-1.57-2.62,8.38,8.38,0,0,0-2.45-1.85,10,10,0,0,0-3.18-1" +
                "v-.1" +
                "a9.28,9.28,0,0,0,4.43-2.82,7.42,7.42,0,0,0,1.67-5,8.34,8.34,0,0,0-1.15-4.65,7.88,7.88,0,0,0-3-2.73,12.9," +
                "12.9,0,0,0-4.17-1.3,34.42,34.42,0,0,0-4.63-.32" +
                "h-13.2Zm7.8-28.8h5.3" +
                "a10.79,10.79,0,0,1,1.85.17,5.77,5.77,0,0,1,1.7.58,3.33,3.33,0,0,1,1.23,1.13,3.22,3.22,0,0,1,.47,1.82," +
                "3.63,3.63,0,0,1-.42,1.8,3.34,3.34,0,0,1-1.13,1.2,4.78,4.78,0,0,1-1.57.65,8.16,8.16,0,0,1-1.78.2" +
                "H165Zm0,14.15h5.9" +
                "a15.12,15.12,0,0,1,2.05.15,7.83,7.83,0,0,1,2,.55,4,4,0,0,1,1.58,1.17,3.13,3.13,0,0,1,.62,2,3.71,3.71,0," +
                "0,1-.47,1.95,4,4,0,0,1-1.23,1.3,4.78,4.78,0,0,1-1.67.7,8.91,8.91,0,0,1-1.83.2" +
                "h-7Z",
        )
    }

    /** Rotten Tomatoes' fresh tomato, critics at 60 % and up. */
    val RtFresh by logo(138.75f, 141.25f) {
        path(
            0xFFF93208,
            "m20.154 40.829" +
                "c-28.149 27.622-13.657 61.011-5.734 71.931 35.254 41.954 92.792 25.339 111.89-5.9071 4.7608-8.2027 " +
                "22.554-53.467-23.976-78.009" +
                "z",
        )
        path(0xFFF93208, "m39.613 39.265 4.7778-8.8607 28.406-5.0384 11.119 9.2082z")
        path(
            0xFF02902E,
            "m39.436 8.5696 8.9682-5.2826 6.7569 15.479" +
                "c3.7925-6.3226 13.79-16.316 24.939-4.6684-4.7281 1.2636-7.5161 3.8553-7.7397 8.4768 15.145-4.1697 " +
                "31.343 3.2127 33.539 9.0911-10.951-4.314-27.695 10.377-41.771 2.334 0.009 15.045-12.617 16.636-19.902 " +
                "17.076 2.077-4.996 5.591-9.994 1.474-14.987-7.618 8.171-13.874 10.668-33.17 4.668 4.876-1.679 14.843" +
                "-11.39 24.448-11.425-6.775-2.467-12.29-2.087-17.814-1.475 2.917-3.961 12.149-15.197 28.625-8.476" +
                "z",
        )
    }

    /** Rotten Tomatoes' rotten splat, critics under 60 %. */
    val RtRotten by logo(145f, 140f) {
        path(
            0xFF0FC755,
            "M47.4 35.342" +
                "c-13.607-7.935-12.32-25.203 2.097-31.88 26.124-6.531 29.117 13.78 22.652 30.412-6.542 24.11 18.095 " +
                "23.662 19.925 10.067 3.605-18.412 19.394-26.695 31.67-16.359 12.598 12.135 7.074 36.581-17.827 34.187" +
                "-16.03-1.545-19.552 19.585.839 21.183 32.228 1.915 42.49 22.167 31.04 35.865-15.993 15.15-37.691-4.439" +
                "-45.512-19.505-6.8-9.307-17.321.11-13.423 6.502 12.983 19.465 2.923 31.229-10.906 30.62-13.37-.85-20.96" +
                "-9.06-13.214-29.15 3.897-12.481-8.595-15.386-16.57-5.45-11.707 19.61-28.865 13.68-33.976 4.19-3.243" +
                "-7.621-2.921-25.846 24.119-23.696 16.688 4.137 11.776-12.561-.63-13.633-9.245-.443-30.501-7.304-22.86" +
                "-24.54 7.34-11.056 24.958-11.768 33.348 6.293 3.037 4.232 8.361 11.042 18.037 5.033 3.51-5.197 1.21-13.9-8.809-20.135" +
                "z",
        )
    }

    /** Rotten Tomatoes' upright popcorn bucket, the audience at 60 % and up. */
    val RtUpright by logo(106.25f, 140f) {
        path(
            0xFFFA3106,
            "M2.727 39.537c-.471-21.981 100.88-25.089 100.88-.42L92.91 117.56c-7.605 26.86-72.064 27.007-79.07.21z",
        )
        path(
            0xFFFFFFFF,
            "M8.809 51.911l9.018 66.639c3.472 4.515 8.498 7.384 9.648 8.022l-6.921-68.576" +
                "c-3.498-1.41-9.881-4.579-11.745-6.083zM28.629 59.776l5.453 68.898c4.926 2.652 11.04 3.391 15.73 3.566" +
                "l-1.258-70.366c-3.414-.024-13.82-.642-19.925-2.098zM97.632 52.121l-9.019 66.643" +
                "c-3.472 4.515-8.498 7.384-9.647 8.022l6.92-68.583c3.5-1.41 9.882-4.579 11.746-6.082zM77.812 59.986" +
                "l-5.453 68.898c-4.926 2.652-11.04 3.391-15.73 3.566l1.258-70.366c3.414-.024 13.82-.642 19.925-2.098z",
        )
        path(
            0xFFFFD600,
            "M6.397 31.252a6.816 6.816 0 1 0 13.632 0a6.816 6.816 0 1 0 -13.632 0zM15.415 27.687" +
                "a6.607 6.607 0 1 0 13.214 0a6.607 6.607 0 1 0 -13.214 0zM24.434 19.769a5.925 5.925 0 1 0 11.85 0" +
                "a5.925 5.925 0 1 0 -11.85 0zM28.943 15.155a6.03 6.03 0 1 0 12.06 0a6.03 6.03 0 1 0 -12.06 0z" +
                "M40.164 17.095a4.929 4.929 0 1 0 9.858 0a4.929 4.929 0 1 0 -9.858 0zM44.883 9.597" +
                "a6.24 6.24 0 1 0 12.48 0a6.24 6.24 0 1 0 -12.48 0zM54.636 9.387a6.554 6.554 0 1 0 13.108 0" +
                "a6.554 6.554 0 1 0 -13.108 0zM63.025 13.635a4.929 4.929 0 1 0 9.858 0a4.929 4.929 0 1 0 -9.858 0z" +
                "M70.156 17.672a5.925 5.925 0 1 0 11.85 0a5.925 5.925 0 1 0 -11.85 0zM74.561 22.706" +
                "a4.352 4.352 0 1 0 8.704 0a4.352 4.352 0 1 0 -8.704 0zM78.232 26.324a5.243 5.243 0 1 0 10.486 0" +
                "a5.243 5.243 0 1 0 -10.486 0zM82.426 34.398a5.768 5.768 0 1 0 11.536 0a5.768 5.768 0 1 0 -11.536 0z",
        )
        path(
            0xFFFFD600,
            "M87.355 35.447c5.79 2.799 1.352-2.213 10.696 2.097-9.574 15.338-74.774 16.892-90.291.525l-.21-3.985" +
                "L38.59 16.99l22.863-6.606 15.52 9.962z",
        )
    }

    /** Rotten Tomatoes' spilled popcorn bucket, the audience under 60 %. */
    val RtSpilled by logo(143.75f, 108.75f) {
        path(
            0xFF07A23B,
            "m96.641 2.9657c28.149 1.101 27.459 97.814 0.825 97.194l-74.45-9.973" +
                "c-25.51-7.211-25.922-69.313-0.534-76.178z",
        )
        path(
            0xFFFFFFFF,
            "m85.419 8.8789-63.171 8.9751c-4.2681 3.3648-6.9679 8.2192-7.5687 9.3296l65.017-6.963" +
                "c1.3226-3.3762 4.3015-9.5395 5.7202-11.342z",
        )
        path(
            0xFFFFFFFF,
            "m78.042 28.008-65.329 5.5498c-2.494 4.757-3.169 10.65-3.3147 15.17l66.739-1.5147" +
                "c0.0074-3.2891 0.55003-13.318 1.9052-19.206z",
        )
        path(
            0xFFFFFFFF,
            "m85.595 94.456-63.251-8.403c-4.2975-3.326-7.0398-8.1557-7.6503-9.2607l65.082 6.3737" +
                "c1.3522 3.3644 4.3852 9.4999 5.8189 11.29z",
        )
        path(
            0xFFFFFFFF,
            "m78.051 75.394-65.375-4.957c-2.536-4.734-3.2627-10.621-3.4481-15.14l66.749 0.9101" +
                "c0.03629 3.2889 0.66694 13.312 2.0737 19.188z",
        )
        path(
            0xFF03621E,
            "m100.36 10.836c-13.099 0.685-19.878 48.223-11.732 71.195l21.342-4.561" +
                "c8.39-24.044 1.28-66.986-9.61-66.634z",
        )
        path(
            0xFFFDD600,
            "m99.087 78.942" +
                "a6.1255 6.1255 0 0 1 -6.1238 6.1255 6.1255 6.1255 0 0 1 -6.1273 -6.122 6.1255 6.1255 0 0 1 6.1202 " +
                "-6.1291 6.1255 6.1255 0 0 1 6.1309 6.1184",
        )
        path(
            0xFFFDD600,
            "m112.96 75.406" +
                "a5.5952 5.5952 0 0 1 -5.5936 5.5952 5.5952 5.5952 0 0 1 -5.5968 -5.592 5.5952 5.5952 0 0 1 5.5903 " +
                "-5.5985 5.5952 5.5952 0 0 1 5.6001 5.5887",
        )
        path(
            0xFFFDD600,
            "m120.39 74.743" +
                "a4.9323 4.9323 0 0 1 -4.9309 4.9323 4.9323 4.9323 0 0 1 -4.9337 -4.9294 4.9323 4.9323 0 0 1 4.928 " +
                "-4.9352 4.9323 4.9323 0 0 1 4.9366 4.9266",
        )
        path(
            0xFFFDD600,
            "m124.1 78.942" +
                "a3.7391 3.7391 0 0 1 -3.738 3.7391 3.7391 3.7391 0 0 1 -3.7402 -3.7369 3.7391 3.7391 0 0 1 3.7358 " +
                "-3.7412 3.7391 3.7391 0 0 1 3.7423 3.7347",
        )
        path(
            0xFFFDD600,
            "m131.08 83.14" +
                "a5.0207 5.0207 0 0 1 -5.0192 5.0207 5.0207 5.0207 0 0 1 -5.0222 -5.0178 5.0207 5.0207 0 0 1 5.0163 " +
                "-5.0236 5.0207 5.0207 0 0 1 5.0251 5.0148",
        )
        path(
            0xFFFDD600,
            "m135.86 91.67" +
                "a5.5952 5.5952 0 0 1 -5.5936 5.5952 5.5952 5.5952 0 0 1 -5.5968 -5.592 5.5952 5.5952 0 0 1 5.5903 " +
                "-5.5985 5.5952 5.5952 0 0 1 5.6001 5.5887",
        )
        path(
            0xFFFDD600,
            "m140.36 97.327" +
                "a3.9158 3.9158 0 0 1 -3.9147 3.9158 3.9158 3.9158 0 0 1 -3.917 -3.9136 3.9158 3.9158 0 0 1 3.9124 " +
                "-3.9181 3.9158 3.9158 0 0 1 3.9192 3.9113",
        )
        path(
            0xFFFDD600,
            "m140.45 99.625" +
                "a4.181 4.181 0 0 1 -4.1798 4.181 4.181 4.181 0 0 1 -4.1822 -4.1786 4.181 4.181 0 0 1 4.1773 -4.1834 " +
                "4.181 4.181 0 0 1 4.1846 4.1761",
        )
        path(
            0xFFFDD600,
            "m134.44 100.55" +
                "a4.8439 4.8439 0 0 1 -4.8425 4.8439 4.8439 4.8439 0 0 1 -4.8453 -4.8411 4.8439 4.8439 0 0 1 4.8397 " +
                "-4.8467 4.8439 4.8439 0 0 1 4.8481 4.8383",
        )
        path(
            0xFFFDD600,
            "m126.84 100.24" +
                "a4.0042 4.0042 0 0 1 -4.0031 4.0042 4.0042 4.0042 0 0 1 -4.0054 -4.0019 4.0042 4.0042 0 0 1 4.0007 " +
                "-4.0065 4.0042 4.0042 0 0 1 4.0077 3.9996",
        )
        path(
            0xFFFDD600,
            "m125.43 97.636" +
                "a5.1091 5.1091 0 0 1 -5.1076 5.1091 5.1091 5.1091 0 0 1 -5.1106 -5.1061 5.1091 5.1091 0 0 1 5.1046 " +
                "-5.112 5.1091 5.1091 0 0 1 5.1135 5.1031",
        )
        path(
            0xFFFDD600,
            "m117.12 98.078" +
                "a5.1091 5.1091 0 0 1 -5.1076 5.1091 5.1091 5.1091 0 0 1 -5.1106 -5.1061 5.1091 5.1091 0 0 1 5.1046 " +
                "-5.112 5.1091 5.1091 0 0 1 5.1135 5.1031",
        )
        path(
            0xFFFDD600,
            "m110.49 97.459" +
                "a3.6065 3.6065 0 0 1 -3.6054 3.6065 3.6065 3.6065 0 0 1 -3.6075 -3.6044 3.6065 3.6065 0 0 1 3.6033 " +
                "-3.6086 3.6065 3.6065 0 0 1 3.6096 3.6023",
        )
        path(
            0xFFFDD600,
            "m105.72 96.929" +
                "a4.0484 4.0484 0 0 1 -4.0472 4.0484 4.0484 4.0484 0 0 1 -4.0496 -4.0461 4.0484 4.0484 0 0 1 4.0449 " +
                "-4.0508 4.0484 4.0484 0 0 1 4.052 4.0437",
        )
        path(
            0xFFFDD600,
            "m94.71 80.271c2.1568-1.7217 5.4319-2.8842 9.5881-3.6062" +
                "l11.579 0.61872 15.203 13.612-2.0329 9.6343-27.047-2.5633-4.7288 1.4584-11.183-17.899z",
        )
        path(
            0xFF09A339,
            "m85.913 71.627c3.2472 12.036 7.0507 22.57 12.64 28.284l-9.9879-1.591s-5.5685-25.456-4.8614-25.544" +
                "c0.70711-0.08839 2.2097-1.149 2.2097-1.149z",
        )
    }

    /** Metacritic's "M" roundel (Commons' `Metacritic_logo_Roundel.svg`): a white "m" on a black disc in a yellow ring. */
    val Metacritic by logo(202f, 202f) {
        path(0xFF000000, "M185.89 98.45a87.45 87.45 0 1 1 0-.105")
        path(
            0xFFF2F2F2,
            "m87.045 165.685 17.05-17.05L71.26 115.8c-1.38-1.38-2.88-3.11-3.685-5.07-1.845-3.915-2.65-10.02 1.845-14.515 " +
                "5.53-5.53 12.9-3.225 20.045 3.92L121.03 131.7l17.05-17.05-32.95-32.95c-1.38-1.38-2.995-3.455-3.8-5.185" +
                "-2.19-4.49-2.075-10.135 1.96-14.17 5.645-5.645 13.015-3.57 21.2 4.61L155.13 97.6l17.05-17.05L139 47.37" +
                "c-16.82-16.82-32.6-16.245-43.43-5.415-4.15 4.15-6.685 8.525-7.95 13.48a33.5 33.5 0 0 0-.46 14.05" +
                "l-.23.235c-8.3-3.455-17.745-1.385-25 5.875-9.68 9.675-9.33 19.93-8.18 25.92l-.35.35-8.405-6.8" +
                "-14.75 14.745c5.185 4.725 11.41 10.485 18.435 17.51z",
        )
        path(
            0xFFFFBD3F,
            "M100.91 1A100 100 0 1 0 201 101v-.12A100 100 0 0 0 100.91 1" +
                "m-.455 21.37a78.325 78.325 0 0 1 78.395 78.235v.09a78.325 78.325 0 1 1-78.4-78.325z",
        )
    }

    /** Letterboxd's three dots (Commons' `Letterboxd_2018_logo_(vertical).svg`, its "Dots" group). */
    val Letterboxd by logo(262f, 97f) {
        path(0xFF40BCF4, "M164.8539323 48.5a48.5730337 48.5 0 1 0 97.1460674 0a48.5730337 48.5 0 1 0 -97.1460674 0z")
        path(0xFF00E054, "M82.4269663 48.5a48.5730337 48.5 0 1 0 97.1460674 0a48.5730337 48.5 0 1 0 -97.1460674 0z")
        path(0xFFFF8000, "M0 48.5a48.5730337 48.5 0 1 0 97.1460674 0a48.5730337 48.5 0 1 0 -97.1460674 0z")
        path(
            0xFF556677,
            "M89.7865169,74.1788779 C85.1226166,66.7319256 82.4269663,57.9300104 82.4269663,48.499439 " +
                "C82.4269663,39.0688676 85.1226166,30.2669524 89.7865169,22.82 C94.4504171,30.2669524 97.1460674,39.0688676 " +
                "97.1460674,48.499439 C97.1460674,57.9300104 94.4504171,66.7319256 89.7865169,74.1788779 Z",
        )
        path(
            0xFF556677,
            "M172.213483,22.82 C176.877383,30.2669524 179.573034,39.0688676 179.573034,48.499439 " +
                "C179.573034,57.9300104 176.877383,66.7319256 172.213483,74.1788779 C167.549583,66.7319256 164.853933,57.9300104 " +
                "164.853933,48.499439 C164.853933,39.0688676 167.549583,30.2669524 172.213483,22.82 Z",
        )
    }

    /** Trakt's circle mark. */
    val Trakt by mark(48f, 48f) {
        path(
            "M45.99 14.39 30.17 30.22l-1.46-1.46 16.31-16.32c-.15-.3-.32-.58-.5-.87" +
                "l-17.2 17.2 2.16 2.16-1.46 1.46-3.62-3.62L43.34 9.82c-.18-.27-.38-.53-.6-.78L23.01 28.78" +
                "l4.31 4.31-1.46 1.46-14.4-14.4 1.46-1.46 8.62 8.62L41.37 7.46c-.12-.14-.26-.28-.4-.42" +
                "C36.62 2.69 30.62 0 24 0S11.38 2.69 7.03 7.03C2.69 11.37 0 17.37 0 24" +
                "c0 13.25 10.75 24 24 24 6.62 0 12.62-2.69 16.97-7.03C45.31 36.64 48 30.64 48 24" +
                "c0-3.42-.71-6.67-2.01-9.61ZM21.54 25.9l-7.93-7.92 1.46-1.46L23 24.44l-1.46 1.46Z" +
                "m2.16-2.16-7.93-7.92 1.46-1.46 7.93 7.92-1.46 1.46Zm.3 19.65c-10.7 0-19.39-8.7-19.39-19.39" +
                "S13.3 4.61 24 4.61c2.91 0 5.72.63 8.33 1.88l-.89 1.88" +
                "c-2.33-1.11-4.84-1.68-7.43-1.68-9.55 0-17.33 7.77-17.33 17.32s7.78 17.33 17.33 17.33" +
                "c6.82 0 13.03-4.03 15.82-10.25l1.89.84C38.6 38.9 31.65 43.41 24.01 43.41Z",
        )
    }

    /** Simkl's mark. */
    val Simkl by mark(1124f, 1124f, originX = 205f, originY = 196f) {
        path(
            "M205.832 970.284" +
                "c0 35.322 1.82 65.9 5.433 91.774 6.709 53.176 28.198 94.359 64.507 123.51 33.579 27.302 88.907 45.656 " +
                "165.984 55.065 63.178 7.983 165.983 11.993 308.45 11.993 234.287 0 377.455-7.982 429.428-23.947 52.859" +
                "-15.964 90.936-45.77 114.232-89.46 23.295-44.153 34.944-113.446 34.944-207.843 0-84.525-11.907-145.798" +
                "-35.645-183.858-15.702-25.836-36.64-45.772-62.885-59.885-26.244-14.074-61.52-24.64-105.9-31.697-43.937" +
                "-7.018-145.452-12.917-304.58-17.622-175.752-5.63-274.576-11.49-296.545-17.584-26.024-7.519-39-28.188-39" +
                "-62.006 0-35.205 12.312-57.03 36.972-65.514 21.97-7.018 92.115-10.566 210.476-10.566 119.65 0 194.955 " +
                "1.427 225.92 4.203 34.942 3.317 55.584 18.04 61.85 44.26 2.25 8.908 3.835 24.833 4.72 47.777" +
                "h271" +
                "c.368-22.442.589-38.83.589-49.127 0-95.475-21.527-161.676-64.58-198.657-31.847-26.683-83.858-45.386" +
                "-156.032-56.183-54.7-7.944-148.4-11.915-281.099-11.915-204.024 0-333.149 4.704-387.407 14.075-60.082 " +
                "10.797-104.942 33.047-134.505 66.748-39.477 44.538-59.198 121.158-59.198 229.823 0 51.555 4.017 93.278 " +
                "12.09 125.129 14.338 57.649 44.822 98.407 91.451 122.276 36.309 18.741 98.861 29.538 187.622 32.353 " +
                "34.058.926 108.444 4.204 223.228 9.833 111.172 5.63 184.23 8.445 219.212 8.445 50.645.926 82.678 8.213 " +
                "96.168 21.787 9.843 9.832 14.783 26.915 14.783 51.286 0 35.63-7.852 58.612-23.518 68.908-11.206 7.018" +
                "-34.502 11.953-69.887 14.73-18.837.963-87.84 1.658-207.011 2.12-86.954-.462-138.265-.924-153.93-1.387" +
                "-31.369-.926-53.338-2.584-65.871-4.936-12.532-2.314-23.738-6.44-33.58-12.996-18.835-13.573-28.014-44.036-27.571-91.389" +
                "H205.832v50.824-.347z",
        )
    }

    /** MDBList's mark. */
    val MdbList by mark(24f, 24f) {
        path(
            "M1.928.029A2.47 2.47 0 0 0 .093 1.673c-.085.248-.09.629-.09 10.33s.005 10.08.09 10.33" +
                "a2.51 2.51 0 0 0 1.512 1.558l.276.108h20.237l.277-.108a2.51 2.51 0 0 0 1.512-1.559" +
                "c.085-.25.09-.63.09-10.33s-.005-10.08-.09-10.33A2.51 2.51 0 0 0 22.395.115l-.277-.109L12.117 0" +
                "C6.615-.004 2.032.011 1.929.029m7.48 8.067 2.123 2.004v1.54c0 .897-.02 1.536-.043 1.527" +
                "s-.92-.845-1.995-1.86c-1.071-1.01-1.962-1.84-1.977-1.84s-.024 1.91-.024 4.248v4.25H4.911V6.085" +
                "h1.188l1.183.006zm9.729 3.93v5.94h-2.63l-.01-4.25-.013-4.25-1.907 1.795a367 367 0 0 1-1.98 1.864" +
                "c-.076.056-.08-.047-.08-1.489v-1.555l2.127-1.995 2.122-1.995 1.187-.005h1.184z",
        )
    }

    /** MyAnimeList's mark. */
    val MyAnimeList by mark(900f, 900f, originX = 25f, originY = 37f) {
        path(
            "M360.18,640.05h-93.37v-215.38h-.85l-71.97,95.92-70.16-95.92h-.96v215.38H29.5v-356.23h88.57" +
                "l75.91,104.66,77.61-104.66h88.58v356.23Z",
        )
        path(
            "M667.97,640.05h-93.37v-112.96h-101.99c.5,36.48,12.42,74.14,35.77,112.96l-75.8,50.14" +
                "c-11.5-17.25-21.42-35.61-29.76-55.09-8.34-19.48-14.71-39.57-19.11-60.26-4.4-20.69-6.6-41.26-6.6-61.7" +
                "s2.31-42.21,6.92-62.76" +
                "c4.61-20.55,11.71-40.12,21.29-58.72,9.58-18.59,21.58-35.1,35.98-49.51,15.83-15.97,32.77-28.19,50.84" +
                "-36.68,18.06-8.48,36.89-14.21,56.48-17.19,19.59-2.98,42.09-4.47,67.5-4.47" +
                "h45.78l21.83,80.27h-73.25" +
                "c-30.38,0-54.35,4.36-71.92,13.08-17.57,8.72-29.85,18.47-36.84,29.24-6.99,10.77-13.65,24.24-19.96,40.4" +
                "h92.84v-71.76h93.37v264.99Z",
        )
        path("M797.69,559.78h122.54l-21.83,80.28h-194.08v-356.23h93.37v275.96Z")
    }

    /** AniList's mark. */
    val AniList by mark(
        363f,
        363f,
        originX = 75f,
        originY = 75f,
        fixed = {
            path(
                0xFF02A9FF,
                "M321.92 323.27V136.6c0-10.698-5.887-16.602-16.558-16.602h-36.433c-10.672 0-16.561 5.904-16.561 16.602" +
                    "v88.651" +
                    "c0 2.497 23.996 14.089 24.623 16.541 18.282 71.61 3.972 128.92-13.359 131.6 28.337 1.405 31.455 15.064 " +
                    "10.348 5.731 3.229-38.209 15.828-38.134 52.049-1.406.31.317 7.427 15.282 7.87 15.282" +
                    "h85.545c10.672 0 16.558-5.9 16.558-16.6v-36.524c0-10.698-5.886-16.602-16.558-16.602z",
            )
        },
    ) {
        path(
            "M170.68 120 74.999 393h74.338l16.192-47.222h80.96L262.315 393h73.968l-95.314-273z" +
                "m11.776 165.28 23.183-75.629 25.393 75.629z",
        )
    }

    /** Plex's chevron. */
    val Plex by mark(269.72f, 269.72f, originX = 636.71f, originY = 89.58f) {
        path("M774.47 359.3H677.74L768.67 224.5L677.74 89.58H774.47L865.4 224.5L774.47 359.3Z")
    }

    /** Jellyfin's mark. */
    val Jellyfin by mark(72f, 72f) {
        path(
            "M24.2116 49.1581C22.6599 46.0424 32.8378 27.5879 35.9999 27.5879C39.1666 27.5895 49.3228 46.0764 47.7882 49.1581" +
                "C46.2536 52.2398 25.7632 52.2738 24.2116 49.1581Z",
        )
        path(
            "M0.481861 64.9951C-4.19479 55.6047 26.4765 0 36 0C45.5328 0 76.153 55.713 71.5274 64.9951" +
                "C66.9018 74.2773 5.15852 74.3856 0.481861 64.9951Z" +
                "M12.7358 56.847C15.8005 62.9995 56.2536 62.9314 59.2843 56.847C62.3149 50.761 42.2515 14.2605 36.0093 14.2605" +
                "C29.767 14.2605 9.67118 50.6944 12.7358 56.847Z",
            evenOdd = true,
        )
    }

    /** Emby's mark. */
    val Emby by mark(24f, 24f) {
        path(
            "M11.041 0c-.007 0-1.456 1.43-3.219 3.176L4.615 6.352l.512.513.512.512-2.819 2.791L0 12.961l1.83 1.848" +
                "c1.006 1.016 2.438 2.46 3.182 3.209l1.351 1.359.508-.496c.28-.273.515-.498.524-.498.008 0 1.266 1.264 2.794 2.808" +
                "L12.97 24l.187-.182c.23-.225 5.007-4.95 5.717-5.656l.52-.516-.502-.513c-.276-.282-.5-.52-.496-.53" +
                ".003-.009 1.264-1.26 2.802-2.783 1.538-1.522 2.8-2.776 2.803-2.785.005-.012-3.617-3.684-6.107-6.193" +
                "L17.65 4.6l-.505.505c-.279.278-.517.501-.53.497-.013-.005-1.27-1.267-2.793-2.805A449.655 449.655 0 0011.041 0z" +
                "M9.223 7.367c.091.038 7.951 4.608 7.957 4.627.003.013-1.781 1.056-3.965 2.32a999.898 999.898 0 01-3.996 2.307" +
                "c-.019.006-.026-1.266-.026-4.629 0-3.7.007-4.634.03-4.625Z",
        )
    }

    /** [kind]'s mark, of the content colour alone. */
    fun backend(kind: BackendKind): Mark = when (kind) {
        BackendKind.PLEX -> Plex
        BackendKind.JELLYFIN -> Jellyfin
        BackendKind.EMBY -> Emby
    }
}

/** A logo of [width] × [height] viewport units (its SVG's viewBox, whose origin is [originX], [originY]), built on first use. */
private fun logo(width: Float, height: Float, originX: Float = 0f, originY: Float = 0f, paths: ImageVector.Builder.() -> Unit) =
    lazy(LazyThreadSafetyMode.NONE) { vector(width, height, originX, originY, paths) }

/** A [Mark]: [tinted]'s paths in the content colour over [fixed]'s, built on first use. */
private fun mark(
    width: Float,
    height: Float,
    originX: Float = 0f,
    originY: Float = 0f,
    fixed: (ImageVector.Builder.() -> Unit)? = null,
    tinted: ImageVector.Builder.() -> Unit,
) = lazy(LazyThreadSafetyMode.NONE) {
    Mark(fixed?.let { vector(width, height, originX, originY, it) }, vector(width, height, originX, originY, tinted))
}

private fun vector(width: Float, height: Float, originX: Float, originY: Float, paths: ImageVector.Builder.() -> Unit) =
    ImageVector.Builder(defaultWidth = (16 * width / height).dp, defaultHeight = 16.dp, viewportWidth = width, viewportHeight = height)
        .apply { if (originX != 0f || originY != 0f) addGroup(translationX = -originX, translationY = -originY) }
        .apply(paths)
        .build()

private fun ImageVector.Builder.path(color: Long, pathData: String) {
    addPath(pathNodes(pathData), fill = SolidColor(Color(color)))
}

private fun ImageVector.Builder.path(fill: Brush, pathData: String) {
    addPath(pathNodes(pathData), fill = fill)
}

/** A path of a [Mark]'s tinted layer. */
private fun ImageVector.Builder.path(pathData: String, evenOdd: Boolean = false) {
    addPath(pathNodes(pathData), fill = SolidColor(Color.Black), pathFillType = if (evenOdd) PathFillType.EvenOdd else PathFillType.NonZero)
}

private val TmdbNavy = Color(0xFF0D253F)
