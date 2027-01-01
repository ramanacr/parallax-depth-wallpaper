# Google Play closed test

How to get **Parallax Depth** (`com.ramanacr.parallaxdepth`) from here to a closed test on Google Play, and then to production. The texts and form answers to paste are in [`PLAY_STORE.md`](PLAY_STORE.md). Google's rules below were checked on 28 December 2026.

## The rule

A **personal** Play Console account created after 13 November 2023 must run a closed test before it can publish to everyone:

- at least **12 testers opted in**,
- for **14 days in a row**, up to the day you apply. A tester who leaves and comes back starts again.

Google also looks at whether testers really used the app, and can ask for more testing if they didn't ([Google's page](https://support.google.com/googleplay/android-developer/answer/14151465)). Invite 15 to 20 people, so that a few can drop out.

Organization accounts and older personal accounts can skip this.

## Step 1: Account (once)

1. Sign up at [play.google.com/console](https://play.google.com/console). It costs 25 USD once.
2. Verify your identity. This can take some days, so start here.
3. Pick a contact email that you don't mind being public: it is shown on the store page.

## Step 2: Upload key (once)

The upload key proves to Google that an update comes from you. Make it on your own computer (it needs Java), and **never put the key or its passwords in the repository or in a chat**.

```bash
keytool -genkeypair -v -keystore upload.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000
```

Keep a copy of `upload.jks` and the password in a safe place.

To let GitHub sign the builds, open the repository's **Settings > Secrets and variables > Actions** and add four secrets:

| Secret | Value |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | the key file as text (see below) |
| `SIGNING_STORE_PASSWORD` | the password you chose |
| `SIGNING_KEY_ALIAS` | `upload` |
| `SIGNING_KEY_PASSWORD` | the same password |

To get the key file as text on Windows (PowerShell; it goes to the clipboard):

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\upload.jks")) | Set-Clipboard
```

On a Mac:

```bash
base64 -i upload.jks | pbcopy
```

## Step 3: Get the file to upload

1. On GitHub, open **Actions > Build**, the newest run on `main`, and choose **Re-run all jobs** (or push a change). The step "Prepare upload key" must say "Release will be signed".
2. Download the artifact `app-release-bundle` and unzip it. The file is `app-play-release.aab`.

## Step 4: Create the app in Play Console

1. **Create app:** name `Parallax Depth: 3D Wallpaper`, English (United States), App, Free.
2. **Set up your app:** fill in the forms with the answers in [`PLAY_STORE.md`](PLAY_STORE.md), sections 3 and 4.
3. **Store listing:** paste the texts from section 1, and upload the graphics and screenshots from section 2.
4. **App signing:** keep Google's choice, a key that Google makes and stores. You then can't lose it.
   - The Play version and an F-Droid version signed with your own key can't replace each other. People stay with the store they installed from.
   - Register the F-Droid key for the same package name in Play Console (**Android developer verification**) before the F-Droid release.

## Step 5: Internal test first (1 day)

1. **Test and release > Testing > Internal testing:** upload the `.aab`, paste the release notes, add your own Google account as a tester, and open the link on your phone.
2. **Uninstall your current test build first.** It is signed with another key, so the Play version can't install over it, and the wallpapers you made in it are deleted.
3. Go through the [checklist](PLAY_STORE.md#7-pre-launch-checklist).

## Step 6: Closed test (14 days or more)

1. Make a [Google Group](https://groups.google.com) for the testers, for example `parallax-depth-testers`, that people can join by themselves. (A list of email addresses in Play Console works too.)
2. **Testing > Closed testing:** use the "Alpha" track, choose all countries, add the group as testers, and set the feedback address.
3. Promote the internal release to it and send it for review. The first review can take some days.
4. When it is approved, copy the web link that lets people join, put it in the invitation below, and send it.
5. Check the number of opted-in testers every few days. The 14 days start when the 12th tester has opted in.
6. Send at least one update during the test that fixes something testers reported. Google asks what you changed.

### Invitation

> Hi! I made an Android app that turns your photos into a 3D live wallpaper, with the clock tucked behind the person or thing in the photo. Google wants at least 12 people to test it for 14 days before I can publish it. Would you help?
>
> 1. Join the testers' group with the Google account of your phone: **[group link]**
> 2. Open this link and tap "Become a tester": **[opt-in link]**
> 3. Install the app from the Play Store link on that page.
> 4. Make a wallpaper from one of your photos and set it.
>
> Please stay in the test and keep the app installed for the full 14 days, and open it every few days. It is free, has no ads and needs no account. Your photos stay on your phone.
>
> If something looks wrong or could be better, tell me: **[email or form]**. A screenshot helps.

### What to ask testers to try

| Day | Try this |
|---|---|
| 1 | Make a wallpaper from a photo of a person, and set it on the home and lock screens |
| 3 | Turn on 3D depth for your photos (a 51 MB download), then tilt the phone |
| 5 | Studio: change the clock's font and colours, and try the split-flap clock |
| 7 | Edit cut-out: erase or restore something with the magic lasso, and with the magnetic lasso |
| 9 | Edit cut-out: put something in a layer of its own and change its depth |
| 11 | Live effects (snow, rain, fireflies), and auto wallpaper with two or more favourites |
| 14 | Tell me what you liked, what annoyed you, and whether you would keep it |

### Questions for a feedback form

1. Which phone do you have?
2. Did you get a wallpaper you like from your own photo? (yes / after some tries / no)
3. How good was the cut-out of the person or thing? (1 to 5)
4. Which parts did you use? (3D depth, Studio, split-flap clock, magic or magnetic lasso, own layers, live effects, auto wallpaper)
5. Did the app crash, freeze or use a lot of battery? What were you doing?
6. What is the one thing you would change?
7. Would you keep using it?

For a crash or a freeze, ask the tester for **Settings > Diagnostics > Copy report**. It holds phone details and recent errors, no photos.

### Log (needed for the application)

| Date | Opted-in testers | Feedback | What I changed |
|---|---|---|---|
| | | | |

## Step 7: Apply for production

Play Console's **Dashboard > Apply for production** asks these questions. Answer from your log, truthfully; only the answers below can be written in advance.

| Question | Answer |
|---|---|
| How easy was it to find testers? | _from your experience_ |
| Did testers use all features? Did they use it as real users would? | _from the feedback form_ |
| What feedback did you get, and how did you collect it? | _from the log_ |
| Who is the app for? | People aged 13 and over who like to personalise their Android phone, above all with photos of their family, pets and travels. |
| What does it offer them? | It turns a photo of theirs into a live wallpaper that moves in 3D as the phone tilts, with the clock behind the subject. All the picture work happens on the phone: no account, no ads. |
| Expected installs in the first year? | _your own estimate_ |
| What did you change because of the test? | _from the log_ |
| How do you know that it is ready? | _from the checklist, the crash reports in Play Console and the log_ |

Google usually answers within 7 days.

## Updates during the test

Raise `versionCode` and `versionName` in `app/build.gradle.kts`, push, download the new `app-release-bundle`, and create a new release in the closed track. Play refuses a `versionCode` that was used before.
