package net.primal.data.account.repository.repository.internal

import io.kotest.matchers.collections.shouldBeEmpty
import kotlin.test.Test

class BundledPermissionsTest {

    @Test
    fun nothingThatSignsOrDecryptsIsApprovedInAdvance() {
        BundledPermissions.mediumTrust
            .filter { it.startsWith("sign_event") || "decrypt" in it }
            .shouldBeEmpty()
    }
}
