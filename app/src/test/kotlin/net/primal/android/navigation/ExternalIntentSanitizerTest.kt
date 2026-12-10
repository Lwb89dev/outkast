package net.primal.android.navigation

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExternalIntentSanitizerTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun share(uri: String) =
        Intent(Intent.ACTION_SEND)
            .setType("image/jpeg")
            .putExtra(Intent.EXTRA_STREAM, Uri.parse(uri))

    private fun Intent.sanitized() = apply { sanitizeAsExternal(context::ownsContentAuthority) }

    @Suppress("DEPRECATION")
    private fun Intent.sharedUri(): Uri? = getParcelableExtra(Intent.EXTRA_STREAM)

    @Test
    fun `a photo shared by another app is kept`() {
        val shared = "content://media/external/images/media/42"

        share(shared).sanitized().sharedUri() shouldBe Uri.parse(shared)
    }

    @Test
    fun `a file path is not accepted as a shared file`() {
        val privateFile = "file:///data/user/0/${context.packageName}/files/datastore/credentials.json"

        share(privateFile).sanitized().sharedUri() shouldBe null
    }

    @Test
    fun `this app's own file provider cannot be shared back into it`() {
        share("content://${context.packageName}.provider/logs/app.log").sanitized().sharedUri() shouldBe null
    }

    @Test
    fun `a user id in front of the authority does not disguise this app's provider`() {
        share("content://0@${context.packageName}.provider/logs/app.log").sanitized().sharedUri() shouldBe null
    }

    @Test
    fun `any other scheme is not accepted as a shared file`() {
        share("android.resource://${context.packageName}/raw/anything").sanitized().sharedUri() shouldBe null
        share("https://example.com/a.jpg").sanitized().sharedUri() shouldBe null
    }

    @Test
    fun `only the acceptable files of a multiple share survive`() {
        val photo = Uri.parse("content://media/external/images/media/1")
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE)
            .setType("image/*")
            .putParcelableArrayListExtra(
                Intent.EXTRA_STREAM,
                arrayListOf(
                    Uri.parse("file:///data/user/0/${context.packageName}/databases/users.db"),
                    photo,
                    Uri.parse("content://${context.packageName}.provider/logs/app.log"),
                ),
            )

        intent.sanitized()

        @Suppress("DEPRECATION")
        intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) shouldBe arrayListOf(photo)
    }

    @Test
    fun `a share keeps its MIME type, which is what routes it to the editor`() {
        share("content://media/external/images/media/42").sanitized().type shouldBe "image/jpeg"
    }

    @Test
    fun `another app cannot drive navigation through extras`() {
        val intent = Intent(Intent.ACTION_VIEW)
            .putExtra("android-support-nav:controller:deepLinkIds", intArrayOf(1, 2))
            .putExtra("android-support-nav:controller:deepLinkExtras", "anything")
            .putExtra("android-support-nav:controller:deepLinkIntent", Intent())
            .putExtra("unrelated", "kept")

        intent.sanitized()

        intent.extras?.keySet() shouldBe setOf("unrelated")
    }

    @Test
    fun `another app cannot open a screen by its route`() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("android-app://androidx.navigation/logout?profileId=abc"))

        intent.sanitized().data shouldBe null
    }

    @Test
    fun `the links the app declares are left alone`() {
        val links = listOf(
            "https://nostrich.org/e/note1abc",
            "nostrconnect://abc?relay=wss%3A%2F%2Frelay.example",
            "nostr:npub1abc",
        )

        links.forEach { link ->
            Intent(Intent.ACTION_VIEW, Uri.parse(link)).sanitized().data shouldBe Uri.parse(link)
        }
    }
}
