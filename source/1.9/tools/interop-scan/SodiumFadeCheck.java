package vesper.engine.bridge;

public final class SodiumFadeCheck {
    public static void main(String[] args) {
        for (String version : new String[]{"0.8.12+mc1.21.11", "0.8.15+mc1.21.11", null, "", "0.8.12+mc1.21.1"}) {
            if (!SodiumFade.reject(version, new SodiumFade.Required() {})
                    || SodiumFade.reject(version, new Object()) || SodiumFade.reject(version, null))
                throw new AssertionError(version);
            if ((SodiumFade.status(version) == SodiumFade.Status.MISSING_SECTION_FADE)
                    != "0.8.12+mc1.21.11".equals(version)) throw new AssertionError(version);
        }
    }
}
