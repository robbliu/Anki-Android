// SPDX-License-Identifier: GPL-3.0-or-later

package com.ichi2.anki.reviewer

import android.content.Context
import androidx.core.content.ContextCompat
import com.ichi2.anki.AnkiActivity
import com.ichi2.anki.R
import com.ichi2.anki.cardviewer.ViewerCommand

/**
 * Handles mapping from an answer button to its position.
 *
 * Anki accepts the ordinal of the answer button, therefore
 * each button can represent multiple answers
 */
enum class AnswerButtons {
    /**
     * Again represents a failure.
     * In Step-Mode, a card is sent to the first step.
     * In Review-Mode, a card is moved to relearning and placed in the learn-queue or learn-day-queue.
     */
    AGAIN,

    /**
     * Hard represents a correct answer that was difficult to recall.
     *
     * In step mode, we stay on the same step and interpolates between the current and next interval.
     *
     * In Review mode, hard uses a lower ease factor and reduces the ease by 15%
     *
     * ## Interpolation
     *
     * Example:
     *
     * * Steps of `[1, 1000]` give a hard interval of 500 minutes (8.3 hours)
     * * Steps of `[100]` give a hard interval of 150 minutes: (100 + (100 * 2))/2 - double the current step if there is only one step
     * * Steps of `[100, 50]` give a hard interval of 100 minutes: (100 + 100) / 2 - use the current step if it is larger than the next step
     * * * This leads to: `Again: 1.7, Hard: 2.5, Good: 1.7` - hard being greater than good
     * * * See: [Anki - Hard/good interval is longer than good/easy](https://faqs.ankiweb.net/hard-good-interval-longer-than-good-easy.html)
     */
    HARD,

    /**
     * In Step-Mode, Good moves to the next step, or performs a regular graduation
     *
     * Good represents a correct answer. It does not affect the ease factor
     */
    GOOD,

    /**
     * In Step-Mode, Easy performs an early graduation
     *
     * In Review mode, easy adds additional bonuses to the interval and increases the ease by 15%
     */
    EASY,

    ;

    fun toViewerCommand(): ViewerCommand =
        when (this) {
            AGAIN -> ViewerCommand.ANSWER_AGAIN
            HARD -> ViewerCommand.ANSWER_HARD
            GOOD -> ViewerCommand.ANSWER_GOOD
            EASY -> ViewerCommand.ANSWER_EASY
        }

    companion object {
        /**
         * Viki Words：四档按钮不再共用上游同一个 drawable（那会让布局里的皮肤被运行时覆盖），
         * 每档单独给一套「暖橙童趣」底色，明暗由 values / values-night 的语义色决定。
         */
        fun getBackgroundColors(ctx: AnkiActivity): IntArray =
            intArrayOf(
                R.drawable.viki_ans_again,
                R.drawable.viki_ans_hard,
                R.drawable.viki_ans_good,
                R.drawable.viki_ans_easy,
            )

        fun getTextColors(ctx: Context): IntArray {
            val color = ContextCompat.getColor(ctx, R.color.viki_ans_text)
            return IntArray(entries.size) { color }
        }
    }
}
