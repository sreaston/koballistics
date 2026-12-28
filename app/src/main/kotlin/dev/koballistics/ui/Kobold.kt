package dev.koballistics.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The crew, on loan from Kobold Krhono. Each drawing is padded to a rectangle so it can be centred. */
enum class Kobold(art: String) {
    Searching(
        """
         \\_____//
        <(  o O  )>   _
          \  "  /    /_\
           \vVv/     |*|
          /(===)\____|_|
           d   b\_/>
        """,
    ),
    Worried(
        """
         \\_____//   ?
        <(  O O  )> ?
          \  "  /
           \~~~/
          /(===)\
           d   b\_/>
        """,
    ),
    Ready(
        """
         \\_____//    ^
        <(  o o  )>   |
          \  "  /     |
           \vVv/      |
          /(===)\_____|
           d   b\_/>  |
        """,
    ),
    Tinker(
        """
         \\_____//
        <(  o -  )>   _  _
          \  "  /     \\//
           \vVv/       ||
          /(===)\______||
           d   b\_/>   ||
        """,
    );

    val art: String = art.trimIndent().trim('\n').lines().let { lines ->
        val width = lines.maxOf { it.length }
        lines.joinToString("\n") { it.padEnd(width) }
    }
}

/** Screen readers skip the art: whatever matters is always in the words beside it. */
@Composable
fun KoboldArt(kobold: Kobold, modifier: Modifier = Modifier, size: Dp = 20.dp) = Art(kobold.art, modifier, size)
