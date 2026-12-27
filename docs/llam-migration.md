# Moving from LeviLauncher Modder to LLAM

LLAM is the next launcher identity of this fork. Its Android package is
`io.github.sang765.llam`, while the final LeviLauncher Modder update keeps
`org.levimc.launcher`. Android treats them as two different apps, so LLAM
cannot update the old package in place and cannot read its private data.

## Release sequence

1. Publish the final LeviLauncher Modder update (`org.levimc.launcher`) with
   the migration dialog and settings/Xbox backup export.
2. Rename the repository to `LLA-Modder`.
3. Publish stable LLAM releases whose APK assets start with `LLAM-`.
4. The old app offers the migration dialog only after it finds a stable,
   non-prerelease LLAM release with a `LLAM-*.apk` asset. Old-brand releases
   moved by the repository rename do not trigger it.

The first LLAM APK must be signed with the same release certificate as the
final old-brand app. The old app verifies both the expected package
(`io.github.sang765.llam`) and the signer before installing a downloaded APK.

Installing LLAM does not uninstall or modify LeviLauncher Modder. Users should
keep the old app until they have imported the backup into LLAM and verified
their launcher and Xbox account state.

The import entry is **Settings → About → Import backup** in LLAM. It asks for
the export password, previews the backup, and replaces the allowlisted
launcher settings and saved Xbox accounts after confirmation.

## Backup scope

The `.llambackup` file contains:

- launcher preference allowlists for features, theme, wallpaper, UI, language
  and mod-menu appearance;
- all saved Microsoft/Xbox accounts and their active selection;
- custom wallpaper files referenced by the restored preferences.

It does not contain Minecraft versions, worlds, resource packs, mods, APKs,
Discord credentials, Android permissions, installer method, storage paths or
caches. Game content needs the existing instance backup flow.

## File format

Version 1 uses a binary envelope with the `LLAM` magic, an envelope version,
PBKDF2-HMAC-SHA256 key derivation, and AES-256-GCM. The inner JSON payload
stores an explicit format version, source package/version, typed preference
entries, file IDs with SHA-256 checksums, and the Xbox account list.

Passwords are mandatory because the payload includes account credentials.
The password is not stored in the file. A wrong password and damaged
ciphertext both fail authentication without changing app data. Import must
validate the whole payload before writing anything.
