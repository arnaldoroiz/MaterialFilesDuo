![MaterialFilesDuo banner](art/material-duo.jpg)

# Material Files Duo

When I switched from Solid Explorer to [Material Files](https://github.com/zhanghai/MaterialFiles), I always missed the dual-pane feature, along with a few other little things Material Files didn't offer.

I used third-party apps to make up for those missing features, but I never stopped using Material Files. I've always loved how simple it is.

## New features

- Dual-pane mode, with the option to use up to three panes.
- Remember the folder in each pane when you close and reopen the app.
- Play audio and music files right in the app.
- Create and extract password-protected `.7z` archives, with optional encryption of file names when creating them.
- An optional trash bin with restore, permanent deletion, and automatic cleanup after a chosen period.
- Custom paths and visibility settings for the standard folders in the navigation drawer.
- Reorder standard folders by dragging, and show SD cards and USB drives automatically when connected.
- Faster SMB discovery on local networks and faster writes to SMB servers.
- Encrypt saved network server credentials on the device and import or export server settings without passwords.
- Disable automatic cloud backup and device-to-device data transfer.
- Built-in icon choices for bookmarks folders.
- Private hide folders from management, touch "About" menu by 3s to reveal them;
- A few quality-of-life improvements to make the app feel even secure and smoother.

Some of these features are optional and can be customized in the app's settings.

I only decided to share it in case these features might be useful to others, too. If you try the app, feel free to report bugs or suggest features you think are missing; I might add them. If you're a Material Files fan like me, I hope you enjoy it.

This is an **unofficial fork**. The original app, its design, architecture, and most of its features are the work of **Hai Zhang** and the [Material Files contributors](https://github.com/zhanghai/MaterialFiles/graphs/contributors). The 7z integration uses [SevenZipJBinding for Android](https://github.com/WirelessAlien/sevenzipjbinding), with [ZipXtract](https://github.com/WirelessAlien/ZipXtract) as a reference. This fork remains under the original project's [GPL-3.0-or-later license](LICENSE).

The trash implementation and several menu icons were adapted from [Matriarch](https://github.com/tommahu-arch/Matriarch), a GPL-3.0-or-later fork by tommahu and contributors.

The network scanning and storage improvements were informed by [VFiles](https://github.com/Victor-root/VFiles). The server encryption, import/export flow, and SMB write buffering were adapted from [Kiln Files](https://github.com/tonival94/KilnFiles), both GPL-3.0-or-later forks.

Download this fork's APKs from [MaterialFilesDuo Releases](https://github.com/arnaldoroiz/MaterialFilesDuo/releases). They are signed separately from the official builds. For the original app, see [Hai Zhang's releases](https://github.com/zhanghai/MaterialFiles/releases).
