# Ryko

Ryko is an Android manga reader fork based on the open-source Yōkai project and the Mihon/Tachiyomi ecosystem.

## Project status

This repository preserves the imported reader, source-extension, library, and tracking functionality while the Ryko rebrand and subsequent product changes are developed.

## Build

- JDK: 21
- Gradle wrapper: 8.14.4
- Universal release APK task: ./gradlew assembleStandardRelease

The release build is configured as a single APK containing the supported ARM and x86 ABIs.

## Upstream and licensing

Ryko is an independent fork and is not affiliated with the original Yōkai maintainers. The upstream project and its contributors retain their respective copyrights. This fork preserves the original Apache-2.0 license and notices; see LICENSE.

- Original Yōkai project: https://github.com/null2264/yokai
- Mihon project: https://github.com/mihonapp/mihon
