**Hide likely spam.** A new option in Settings → Web of Trust, off by default, hides replies from accounts outside your network that write like spammers, in threads and under articles, and keeps them out of your notifications. A button shows them, and "Not spam" in a note's menu exempts its author.

**Decided on your phone.** The open source [nspam](https://huggingface.co/barrydeen/nspam) model ships inside the app and reads only replies already downloaded: nothing is fetched or sent. It is a guess and can be wrong, which is why replies are hidden rather than removed. Old Android versions that cannot run it, such as Android 8, do not show the option.

See the [changelog](https://github.com/Lwb89dev/outkast/blob/v2.13.0/CHANGELOG.md) for full details.
