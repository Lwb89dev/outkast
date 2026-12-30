# nspam

The on-device reply-spam classifier behind "Hide likely spam", copied unmodified from its author:

- the model and its test fixtures from [barrydeen/nspam](https://huggingface.co/barrydeen/nspam) (MIT);
- the Kotlin that runs it from [barrydeen/wisp](https://github.com/barrydeen/wisp) (MIT, see `LICENSE`).

`upstream.json` records the exact commit, model version and hashes. **Do not edit these files**: fixes belong
upstream, and our own code is in `app/src/main/kotlin/net/primal/android/spam`. To take a new release:

```
python3 -I tools/nspam/sync.py
./gradlew :app:testDebugUnitTest --tests '*NSpamParityTest'
```

The test replays the author's fixtures and fails if the code and the model no longer agree; in that case
keep the previous copy. The app never downloads a model: an update reaches users with a release. The weekly
"nspam upstream" workflow fails when there is something newer to take.
