package com.nuvio.app.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class PosterTitleTest {
    @Test
    fun includesTheReleaseYearWithoutDuplicatingIt() {
        assertEquals("Dune (2021)", posterTitleForClipboard(" Dune ", "2021-10-22"))
        assertEquals("Dark (2017)", posterTitleForClipboard("Dark", "2017–2020"))
        assertEquals("Dune (1984)", posterTitleForClipboard("Dune (1984)", "1984"))
        assertEquals("1917 (2019)", posterTitleForClipboard("1917", "2019"))
    }

    @Test
    fun unknownDatesLeaveTheTitleAlone() {
        assertEquals("Alien", posterTitleForClipboard("Alien", null))
        assertEquals("Alien", posterTitleForClipboard("Alien", "Unknown"))
        assertEquals("Alien", posterTitleForClipboard("Alien", "123456"))
    }
}
