package forgeadapter.screen;

/**
 * When Adventure's screen stream turns Forge's continuous rendering off (ScreenStream.keepIdle in
 * the adventure sources). Apart from libGDX so it can be tested.
 */
public final class IdlePacing {
    private IdlePacing() { }

    /**
     * True when no one watches and Forge has continuous rendering on.
     *
     * @param continuous Forge's continuous rendering, or null while libGDX has no graphics yet
     *                   (Gdx.app is set before Gdx.graphics, and the idle thread starts in between)
     */
    public static boolean turnOff(boolean watched, Boolean continuous) {
        return !watched && Boolean.TRUE.equals(continuous);
    }
}
