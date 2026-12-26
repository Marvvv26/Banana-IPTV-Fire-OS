# Banana IPTV for Fire TV

A clean, remote-friendly IPTV player for Amazon Fire TV and Android TV. Sign in with the Xtream Codes details from **your own IPTV service** to watch Live TV, Movies and Series.

> **Banana IPTV is only a player.** It comes with no channels, films, series, playlists or subscriptions, and it isn't linked to, or endorsed by, any IPTV provider. Only use it with services you are legally allowed to use. See the [Terms of use](TERMS.md).

## Features
- Live TV with a programme guide, favourites and recently watched channels
- Movies and Series with posters, Continue watching and next-episode playback
- Football: today's and upcoming matches found in your own channel list
- Search across everything, plus a search box on each page
- Profiles with their own favourites and history, a kids' profile option and PIN locks
- Subtitle size, colour and timing, preferred sound language, hidden categories and programme reminders
- VLC's playback engine, with subtitles and audio-track choice
- Your password is encrypted on the device, and the app sends nothing to anyone but your own service ([Privacy](PRIVACY.md))

## Install on a Fire TV Stick
1. On the Fire TV, install **Downloader** (by AFTVnews) from the Amazon Appstore.
2. Go to **Settings › My Fire TV › Developer options** and allow apps from unknown sources for **Downloader**. If you can't see Developer options, open **Settings › My Fire TV › About** and press OK on the device name 7 times.
3. Open Downloader and type the code **3593294** (or the address `aftv.news/3593294`). The full address is:
   ```
   https://github.com/Marvvv26/Banana-IPTV-Fire-OS/releases/latest/download/BananaIPTV.apk
   ```
4. Press **Install**, then **Open**. Accept the notice, then sign in with your own service's server, username and password.

The link above always gets the newest version. From 1.0.3 the app also tells you when there's an update and installs it for you; you can still run the code again and install over the top. Your logins and settings stay either way.

Supports Fire OS 6 and newer (every Fire TV Stick since 2017) and Android TV 7.1+. Not supported: the Vega OS "Fire TV Stick 4K Select".

## What's new in 1.0.4
- **Add a whole category to Football:** in Live TV, highlight a category (e.g. UK | SKY SPORTS or UK | EPL HUB), press ☰ and choose "Add to Football". Every channel in it is checked, but only football shows up.
- **Smarter Football page:** darts, snooker, rugby, cricket and other "Championship" or "World Cup" events no longer sneak in; highlights, recaps and magazine shows are left out; matches are named by team ("Coventry City v Chelsea") with every channel showing it on one tile, using the kick-off time when the guide gives it.
- **Event channels** are shown by fixture and time, oldest-dated ones are dropped, and an event channel for a match in the guide joins that match's tile.

## What's new in 1.0.3
- **Update notices:** the app checks for a new version (at most twice a day) and offers **Update now**, which downloads and installs it for you, keeping your logins and settings. You can also check yourself in Settings › About. The first time, Fire TV asks you to allow Banana IPTV to install apps: switch it on, press Back and choose Update again.

## What's new in 1.0.2
- **Subtitles your way:** white or yellow text, and an optional black box behind it (Settings › Playback).
- **Subtitle and sound timing:** in the player, press ☰ › Subtitle timing or Sound timing to nudge them in half-second steps.
- **Preferred sound language:** films with several soundtracks start in your language (Settings › Playback).
- **PIN lock:** set a 4-digit PIN to lock profiles and hide adult categories until it's entered (Settings › PIN & categories).
- **Hide categories:** highlight a category, press ☰ and choose Hide. Bring them back in Settings › PIN & categories.
- **Reminders:** press ☰ on a channel to be reminded about its next programme, or on a Football match for 5 minutes before kick-off. Your reminders are listed in Settings › History.

## What's new in 1.0.1
- Subtitle size in Settings › Playback (Small to Extra large).
- Search boxes on Live TV, Movies and Series keep spaces as you type.
- Football: fewer non-football programmes in the match list.

## Legal
- [Terms of use](TERMS.md)
- [Privacy notice](PRIVACY.md)
- [Open-source notices](THIRD-PARTY-NOTICES.md) (the app uses LibVLC from VideoLAN, under the LGPL-2.1)
- [Licence](LICENSE): all rights reserved; free to download and use.

The app is independent and is not affiliated with Amazon, VideoLAN, or any broadcaster, sports league or IPTV provider. Rights holders can contact the author through this repository's Issues.

## How it's built
GitHub Actions builds and signs every version from this source, and attaches it to [Releases](../../releases). Every push is scanned with Semgrep, and Dependabot keeps components up to date. The signing key is held only in the repository's secrets.
