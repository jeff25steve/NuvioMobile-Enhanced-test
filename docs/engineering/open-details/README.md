### Detail page component verification

These are isolated Compose Desktop 1.13.0 renders of the cast, network, detail rows and attribution controls, tested at 390 and 800 logical pixels. The harness uses local images, English labels and Material dark colors. Navigation, Coil, device fonts, Liquid Glass effects and Android rendering need device checks.

| Baseline without credentials | Enriched |
|---|---|
| ![Before](base390.png) | ![After](after390.png) |

[Tablet width](after800.png)

Breaking Bad cast, roles and images from [TVmaze](https://www.tvmaze.com/shows/169/breaking-bad). Selected and merged data is available under [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). [AMC logo](https://commons.wikimedia.org/wiki/File:AMC_logo_2019.svg) from Wikimedia Commons. Wikidata facts are CC0. No rights in the underlying show or trademarks are claimed.

Verify without profile and build credentials using a populated catalogue. Open tt0133093, tt0120737, tt1375666, tt0903747 and tt0944947. Confirm immediate addon display, correct sequence in both film collections, no collection for Inception, unchanged episode and stream IDs, working attribution links and no extra public requests during private viewing. Recheck with TMDB configured, enrichment disabled and offline.
