package net.primal.android.core.push

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import net.primal.android.MainActivity
import net.primal.android.user.accounts.UserAccountsStore
import net.primal.android.user.accounts.active.ActiveAccountStore

/** An unexported Activity lets a notification select its owning account before navigation. */
@AndroidEntryPoint
class NotificationOpenActivity : ComponentActivity() {
    @Inject lateinit var accounts: UserAccountsStore

    @Inject lateinit var activeAccount: ActiveAccountStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            val ownerId = intent.getStringExtra(OWNER_ID)
            if (ownerId != null && accounts.findByIdOrNull(ownerId) != null) {
                activeAccount.setActiveUserId(ownerId)
                activeAccount.activeUserId.first { it == ownerId }
                startActivity(
                    Intent(this@NotificationOpenActivity, MainActivity::class.java).apply {
                        action = Intent.ACTION_VIEW
                        data = intent.data
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                )
            }
            finish()
        }
    }

    companion object {
        const val OWNER_ID = "notification_owner_id"
    }
}
