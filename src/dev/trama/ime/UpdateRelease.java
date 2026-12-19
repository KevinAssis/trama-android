package dev.trama.ime;

final class UpdateRelease {
    static final String REPOSITORY = "KevinAssis/trama-android";
    final String version;
    final String downloadUrl;

    private UpdateRelease(String version, String downloadUrl) {
        this.version = version;
        this.downloadUrl = downloadUrl;
    }

    static UpdateRelease newer(String installed, String tag, String assetName, String downloadUrl) {
        if (tag == null || !tag.startsWith("v")) return null;
        String version = tag.substring(1);
        if (!isNewer(installed, version)) return null;
        String expectedName = "trama-" + version + ".apk";
        String expectedUrl = "https://github.com/" + REPOSITORY + "/releases/download/" + tag + "/" + expectedName;
        return expectedName.equals(assetName) && expectedUrl.equals(downloadUrl)
            ? new UpdateRelease(version, downloadUrl) : null;
    }

    private static boolean isNewer(String installed, String latest) {
        int[] local = versionParts(installed);
        int[] remote = versionParts(latest);
        if (local == null || remote == null) return false;
        for (int i = 0; i < local.length; i++) {
            if (remote[i] != local[i]) return remote[i] > local[i];
        }
        return false;
    }

    private static int[] versionParts(String version) {
        if (version == null || !version.matches("(0|[1-9][0-9]{0,8})(\\.(0|[1-9][0-9]{0,8})){2}"))
            return null;
        String[] parts = version.split("\\.");
        return new int[]{Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])};
    }
}
