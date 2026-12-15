# Plain PDF Signer privacy policy

Effective date: 11 December 2026

This policy covers the PlainOSS app **Plain PDF Signer** for Android and iOS, application ID and bundle ID `app.plainoss.pdfsigner`, published by **schibum**.

## Documents and files

Plain PDF Signer processes every PDF strictly on your device. On Android, the app uses the system Storage Access Framework (`OpenDocument` / `CreateDocument`), Android's "Open with" / "Share" intents, and a private `FileProvider` to share exported copies—it does not request broad storage or media permissions. On iOS, the app uses the system Document Picker (`UIDocumentPickerViewController`) and Share Sheet (`UIActivityViewController`).

Your original PDF file is never overwritten. When you export or share, Plain PDF Signer creates a new flattened PDF copy (`<filename>-signed.pdf`) containing your vector ink and text overlays. If you unlock a password-protected PDF, your password is kept in memory only for the active session and is never written to disk; any temporary unlocked working copy used for on-screen rendering is deleted immediately when you close the document.

## Network

On Android, Plain PDF Signer requests **zero permissions**—it does not request the internet permission, so it is physically incapable of sending documents or data anywhere. On iOS, the app contains no networking code and makes no network connections of its own.

## Saved signatures, quick-fill snippets and local drafts

Saved signatures, initials, optional quick-fill snippets (name, email, phone, address—which start empty), theme preference, and unfinished local drafts are stored solely in private app storage on your device. When you place stamps on a PDF without exporting yet, Plain PDF Signer keeps a temporary copy of the original PDF in private no-backup app storage so you can resume signing in one tap—viewing a PDF without stamping leaves no copy behind, and for password-protected PDFs only the original encrypted bytes are kept (never decrypted plaintext or passwords). Draft checkpoints and their temporary local PDF copies are deleted automatically as soon as you export the signed PDF or discard the draft.

You can delete individual signatures, discard drafts, or clear all quick-fill snippets inside the app, and clearing app storage or uninstalling the app removes all stored data. On Android, cloud backup and device transfer are disabled (`allowBackup="false"` and `data_extraction_rules.xml` excludes all app files). On iOS, saved signatures and preferences live in the app's Application Support folder, temporary draft checkpoints live in Caches, and temporary draft PDF copies in Application Support are explicitly marked excluded from iCloud and device backups (`NSURLIsExcludedFromBackupKey`).

## Accounts, advertising and analytics

Plain PDF Signer does not require an account, includes no advertising or analytics SDK, adds no watermarks, and operates no server that collects data from this app. Google Play, the App Store, Android and iOS may process data independently of PlainOSS.

## Contact and updates

Contact the PlainOSS maintainers at [help@plainoss.app](mailto:help@plainoss.app) or through the [project issue tracker](https://github.com/plainoss/plainoss/issues). Changes to this policy will be published at this URL with an updated effective date.
