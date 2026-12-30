# Third-Party Notices

The original Android IME code in this repository is licensed under the MIT License.
The bundled offline Chinese handwriting recognition stroke models and matching algorithm derive from the following open-source projects:

## 1. MakeMeAHanzi (`app/src/main/assets/hw/mmah.json`)
- **Project**: Make Me a Hanzi (https://github.com/skishore/makemeahanzi)
- **License**: ARPHIC Public License (graphics/stroke data) & LGPL-3.0 (dictionary data)
- **Purpose**: Offline stroke geometry dataset covering 9,500+ Chinese characters.

## 2. HanziLookup / HanziLookupJS (`app/src/main/assets/hw/orig.json` & matcher algorithm)
- **Project**: HanziLookupJS (https://github.com/gugray/HanziLookupJS) / HanziLookup (by Jordan Kiang)
- **License**: LGPL-3.0 / MIT
- **Purpose**: Sub-stroke feature extraction and offline Chinese handwriting matching data (15,600+ character variants).

## 3. Online Cloud Recognition (Optional, Toggleable)
- When the user enables online recognition ("云✓"), stroke coordinates are sent to Google Input Tools handwriting endpoint (`www.google.cn` / `inputtools.google.com`) for neural recognition. Users can switch to 100% offline mode anytime with one tap.
