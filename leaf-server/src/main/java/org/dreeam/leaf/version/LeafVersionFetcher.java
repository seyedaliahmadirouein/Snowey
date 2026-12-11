package org.dreeam.leaf.version;

import org.galemc.gale.version.AbstractPaperVersionFetcher;

public class LeafVersionFetcher extends AbstractPaperVersionFetcher {

    // Snowey - display rename: keep the leafmc.one download/API endpoints as the
    // upstream source of builds (this fork tracks Leaf upstream), but surface the
    // project display name as "Snowey" so the version-update banner and the
    // /version command identify this fork correctly.
    public static final String DOWNLOAD_PAGE = "https://github.com/seyedaliahmadirouein/Snowey/releases";
    public static final String API_URL = "https://api.leafmc.one/v2/projects/leaf/versions/" + AbstractPaperVersionFetcher.BUILD_INFO.minecraftVersionId() + "/builds";
    public static final String USER_AGENT = null;

    public LeafVersionFetcher() {
        super(
            DOWNLOAD_PAGE,
            "Snowey",
            "Snowey",
            "seyedaliahmadirouein",
            "Snowey",
            API_URL,
            USER_AGENT,
            ApiType.BIBLIOTHEK
        );
    }
}
