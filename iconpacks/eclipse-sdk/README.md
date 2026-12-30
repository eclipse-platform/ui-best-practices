# Icon Packs of the Eclipse SDK

The icons of [Eclipse Dual Tone](../eclipse-dual-tone/) are shipped as icon packs, one per Eclipse project, which
users enable in _Preferences > General > Appearance_ and products in their `plugin_customization.ini` with
`org.eclipse.e4.ui.iconpacks/enabledIconPacks=<pack IDs>`:

| Pack bundle | Replaces icons of |
|-------------|-------------------|
| `org.eclipse.sdk.iconpacks.dualtone.platform` | the Eclipse Platform, including Platform UI, debug, team, help and update UI |
| `org.eclipse.sdk.iconpacks.dualtone.jdt` | the Java development tools |
| `org.eclipse.sdk.iconpacks.dualtone.pde` | the Plug-in Development Environment, including the e4 tools |

## Generating the packs

The icons exist only once, in `../eclipse-dual-tone/`.
`icon-pack-generator/GenerateIconPack.java` copies the icons of each pack into its `icons/` and writes its
`iconpack.properties`, from `../eclipse-dual-tone/icon-mapping.json` and `icon-packs.properties`, which assigns
the bundles of the original icons to the packs.
The Maven build runs it for each pack, and nothing it generates is committed.
As a pack's content comes from outside its folder, its qualifier follows the commits to these sources as well
(`jgit.additionalPaths` of Tycho, configured in `pom.xml`), so that the Eclipse build ships changed icons.

## Building

`mvn clean verify` in this directory, with Java 25, builds the packs into `bundles/*/target/` and a p2 repository
with the feature `org.eclipse.sdk.iconpacks.dualtone` into `repository/target/repository/`.
The build is pomless like those of the Eclipse SDK repositories, with `eclipse-platform-parent` as parent, so that
the Eclipse SDK build can include it.
To work on the packs in the Eclipse IDE, import this directory with _File > Import > Existing Maven Projects_,
which generates the packs.
After the icons or the mapping changed, for example by a pull, generate them again with _Maven > Update Project_,
or with a JDK 17 or newer by running `java icon-pack-generator/GenerateIconPack.java` in this directory and
refreshing the pack projects.

## Adding a pack

Copy a pack bundle in `bundles/` and adapt its names, assign the bundles of its project to it in
`icon-packs.properties`, and add it to `features/org.eclipse.sdk.iconpacks.dualtone/feature.xml`.

## Versions

As for every bundle of the Eclipse SDK, increase the last segment of the version of a pack (`Bundle-Version` in
`META-INF/MANIFEST.MF`) and of the feature (`version` in `feature.xml`) once per release, with the first change
of their content.
As the qualifiers of all packs follow all of their sources, any change to an icon or the mapping counts as a change of every pack.
The pull request build fails with "Only qualifier changed for" when an increase is missing.
