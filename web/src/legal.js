// Legal texts shown in Settings › Legal (and, in short form, on first start).
// The same texts are in the repository as TERMS.md, PRIVACY.md and THIRD-PARTY-NOTICES.md.

const TERMS_VERSION = 1;   // bump when the terms change, so people see them again

const SHORT_NOTICE =
  'Banana IPTV is only a player. It comes with no channels, films, series, playlists or subscriptions, ' +
  'and it is not linked to any IPTV provider.\n\n' +
  'Only add services you are legally allowed to use. Many IPTV subscriptions sold online do not have the rights ' +
  'to what they show, and watching them can be illegal (in the UK it can be a criminal offence). ' +
  'You are responsible for the services you add and what you watch.\n\n' +
  'By continuing you agree to the Terms of use (Settings › Legal).';

const TERMS = [
  ['Terms of use', [
    'These terms apply to the Banana IPTV app ("the app"). By installing or using the app you agree to them. If you do not agree, do not use the app and uninstall it.',
  ]],
  ['1. What the app is', [
    'The app is a media player for IPTV services that use the Xtream Codes login format. It plays streams from a service you add yourself, using your own login.',
    'The app does not contain, host, sell, recommend or link to any channels, films, series, playlists, subscriptions or IPTV services, and none are provided with it.',
  ]],
  ['2. Your responsibility', [
    'You must only use the app with services you are legally entitled to use, and only in line with the laws where you live.',
    'Many IPTV subscriptions sold online do not hold the rights to the channels, films or sports they offer. Accessing them can infringe copyright and, in the UK and elsewhere, can be a criminal offence for the viewer as well as the seller.',
    'You are solely responsible for the services you add to the app, for your login details, and for what you watch.',
  ]],
  ['3. No affiliation', [
    'The app is an independent project. It is not affiliated with, endorsed or sponsored by any IPTV provider, broadcaster, sports league or competition, Amazon, or VideoLAN.',
    'Names of channels, programmes, competitions and providers are shown only as your own service supplies them, or to help you find items in your own list. They belong to their respective owners.',
  ]],
  ['4. Licence to use the app', [
    'The app is © 2026 the Banana IPTV author. All rights reserved, except as set out here and in the licences of the open-source components listed in Settings › Legal.',
    'You may download, install and use the app free of charge for personal, non-commercial use. You may not sell the app, charge for it, bundle it with paid services or devices, or distribute modified versions of it.',
    'Nothing in these terms limits any right you have under the licences of the open-source components included in the app (see the notices).',
  ]],
  ['5. No warranty', [
    'The app is provided free of charge and "as is", without any warranty, express or implied, including that it will work without errors or interruptions, or with any particular service or device.',
  ]],
  ['6. Limitation of liability', [
    'To the fullest extent permitted by law, the author is not liable for any loss or damage of any kind arising from the use of, or inability to use, the app, including loss of data, or any claims related to services you use with it.',
    'Nothing in these terms excludes or limits liability that cannot be excluded or limited by law, including liability for death or personal injury caused by negligence, or for fraud.',
  ]],
  ['7. Rights holders', [
    'The app and its repository hold no copyrighted media. If you believe the app is being promoted or used with your content without permission, the content is supplied by a third-party service, not by the app. You can contact the author through the repository on GitHub (Issues).',
  ]],
  ['8. Changes and law', [
    'These terms may be updated with new versions of the app; the app shows you when they change. These terms are governed by the laws of England and Wales.',
  ]],
];

const PRIVACY = [
  ['Privacy', [
    'The author of Banana IPTV collects no data about you. The app has no account, no adverts, no analytics and no tracking, and it never sends anything to the author.',
  ]],
  ['Your IPTV login', [
    'The server address and username you enter are stored on this device. Your password is encrypted with a key held in the device\'s secure key store (Android Keystore) and is never shown again.',
    'Your login is sent only to the server you entered, which is needed to sign in and play streams.',
  ]],
  ['What the app connects to', [
    'Only the IPTV server you added, and the addresses of pictures (posters, channel logos) that your service supplies. Those services have their own privacy policies.',
    '"Open in VLC" passes the stream address to the VLC app on your device.',
  ]],
  ['What stays on this device', [
    'Your playlists, profiles, favourites, watch positions, recently watched channels, settings and the diagnostics log. None of it leaves the device, and it is deleted when you uninstall the app. You can also clear history in Settings › History.',
  ]],
];

const NOTICES = [
  ['Open-source notices', [
    'The app includes the following open-source software. Each is distributed under its own licence, which applies to that component only.',
  ]],
  ['LibVLC for Android (VideoLAN)', [
    'Package org.videolan.android:libvlc-all, version 3.7.8. Copyright © VideoLAN and the VLC authors. Licensed under the GNU Lesser General Public License, version 2.1 (LGPL-2.1); the full licence text follows below.',
    'LibVLC is included unmodified, as separate shared libraries inside the app. Its complete source code is available from VideoLAN at https://code.videolan.org/videolan/libvlcjni and https://code.videolan.org/videolan/vlc. You may replace it with a modified version; to make that possible, the author will on request provide the materials needed to rebuild the app with your version of the library.',
    'LibVLC in turn includes third-party libraries (for example FFmpeg) under their own open-source licences, as documented by VideoLAN with its source code.',
  ]],
  ['Trademarks', [
    'VLC is a trademark of VideoLAN. Amazon, Fire TV and all related marks are trademarks of Amazon.com, Inc. or its affiliates. They are mentioned only to describe compatibility; no endorsement is implied.',
  ]],
];

module.exports = { TERMS_VERSION, SHORT_NOTICE, TERMS, PRIVACY, NOTICES };
