package art.moodframe.model;

/**
 * The action of the full view a chat entry was made by, "Cut out" or "Upscale" of Nano Banana 3, with its fixed
 * prompt; the entry keeps it with its target and source image, so "Reuse" builds the action again.
 *
 * @param kind       the action
 * @param target     the resolution of the result, for example {@code 4K}
 * @param sourcePath the file of the source image, the reference image of the order
 * @since 2.1.9
 */
public record EntryAction(Kind kind, String target, String sourcePath) {

    /** The actions of the full view. */
    public enum Kind {

        /** Isolates the main subject on a transparent background. */
        CUT_OUT("Isolate the main subject of the image on a fully transparent background. Keep the subject exactly "
                + "as it is, with clean and precise edges, and remove everything else."),

        /** Enlarges the image to the target resolution, keeping composition and aspect ratio. */
        UPSCALE("Upscale the image to a higher resolution. Keep the composition, the aspect ratio, the colors and "
                + "every detail exactly as they are; only add sharpness and fine detail.");

        private final String prompt;

        Kind(String prompt) {
            this.prompt = prompt;
        }

        /** @return the fixed English prompt the order sends */
        public String prompt() {
            return prompt;
        }
    }

    /** The largest resolution "Cut out" orders. */
    public static final String MAX_CUT_OUT = "4K";

    /**
     * Gets the kind of a stored name.
     *
     * @param name the stored name (may be null)
     * @return the kind, null for null or an unknown name
     */
    public static Kind kindOf(String name) {
        for (Kind kind : Kind.values()) {
            if (kind.name().equals(name))
                return kind;
        }
        return null;
    }
}
