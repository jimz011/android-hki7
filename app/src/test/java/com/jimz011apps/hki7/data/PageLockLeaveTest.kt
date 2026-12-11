package com.jimz011apps.hki7.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLockLeaveTest {
    /** The pager keeps the page composed, so it has to be locked before it slides back in. */
    @Test
    fun immediatePageLocksTheMomentItIsLeft() {
        AppLockSession.unlockPage("page")
        assertTrue("page" in AppLockSession.unlockedPages.value)
        AppLockSession.pageLeft("page", 0)
        assertFalse("page" in AppLockSession.unlockedPages.value)
    }

    @Test
    fun leavingOnePageKeepsOthersUnlocked() {
        AppLockSession.unlockPage("a")
        AppLockSession.unlockPage("b")
        AppLockSession.pageLeft("a", 0)
        assertTrue("b" in AppLockSession.unlockedPages.value)
    }
}
