# Baby Monitor: App Store listing

Text files per App Store locale were generated from the Play listing by
`tools/release/asc-listings-from-play.py` once and then edited by hand for iOS: they are the
source of truth now. Rerunning the generator only fills in missing files (`--force` would
overwrite these edits). `tools/release/asc-validate-listings.py` checks them and
`tools/release/asc-upload-listing.py` uploads them.

## Screenshots

None are generated. Take real screenshots of the iOS app and put them in
`<locale>/screenshots/<device>/`, named so they sort in display order (`01-….png`), at most
10 per folder. Locales without screenshots use the primary locale's (en-US).

| Folder       | Device                                     | Display type            | Portrait size (px)         |
| ------------ | ------------------------------------------ | ----------------------- | -------------------------- |
| `iphone-6.9` | 6.9" iPhone (required)                     | `APP_IPHONE_67`         | 1320 × 2868 or 1290 × 2796 |
| `ipad-13`    | 13" iPad (required: the app supports iPad) | `APP_IPAD_PRO_3GEN_129` | 2064 × 2752 or 2048 × 2732 |

Landscape images use the same sizes rotated. PNG or JPEG, no transparency. Check the
current specifications before the first upload:
https://developer.apple.com/help/app-store-connect/reference/app-information/screenshot-specifications
