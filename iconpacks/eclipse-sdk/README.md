# Icon Packs of the Eclipse SDK

The icons of [Eclipse Dual Tone](../eclipse-dual-tone/) are shipped as icon packs, one per Eclipse project, which
users enable in _Preferences > General > Appearance_ and products in their `plugin_customization.ini` with
`org.eclipse.e4.ui.iconpacks/enabledIconPacks=<pack IDs>`:

| Pack bundle | Replaces icons of |
|-------------|-------------------|
| `org.eclipse.ui.iconpacks.dualtone.platform` | the Eclipse Platform, including Platform UI, debug, team, help and update UI |
| `org.eclipse.ui.iconpacks.dualtone.jdt` | the Java development tools |

## Generating the packs

The icons exist only once, in `../eclipse-dual-tone/`.
`icon-pack-generator/GenerateIconPack.java` copies the icons of each pack into its `icons/` (not committed) and
writes its `iconpack.properties` (committed), from `../eclipse-dual-tone/icon-mapping.json` and
`icon-packs.properties`, which assigns the bundles of the original icons to the packs.
The Maven build and the import into the IDE run it for each pack.
To regenerate all packs without Maven, run it in this directory with a JDK 17 or newer:

```bash
java icon-pack-generator/GenerateIconPack.java
```

`iconpack.properties` contains a hash of the pack's icons, so that every icon change changes the pack's folder and
the Eclipse build gives the pack a new qualifier.
Commit it with every change of the icons or the mapping: the pull request build fails if it is not up to date.

## Building

`mvn clean verify` in this directory, with Java 25, builds the packs into `bundles/*/target/` and a p2 repository
with the feature `org.eclipse.sdk.iconpacks.dualtone` into `repository/target/repository/`.
The build is pomless like those of the Eclipse SDK repositories, with `eclipse-platform-parent` as parent, so that
the Eclipse SDK build can include it.
To work on the packs in the Eclipse IDE, import this directory with _File > Import > Existing Maven Projects_.

## Adding a pack

Copy a pack bundle in `bundles/` and adapt its names, assign the bundles of its project to it in
`icon-packs.properties`, and add it to `features/org.eclipse.sdk.iconpacks.dualtone/feature.xml`.

## Versions

As for every bundle of the Eclipse SDK, increase the last segment of the version of a pack (`Bundle-Version` in
`META-INF/MANIFEST.MF`) and of the feature (`version` in `feature.xml`) once per release, with the first change
of their content.
The pull request build fails with "Only qualifier changed for" when this is missing.
