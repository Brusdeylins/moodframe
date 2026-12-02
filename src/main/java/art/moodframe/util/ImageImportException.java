package art.moodframe.util;

import java.io.IOException;
import java.util.Locale;

/**
 * An image that cannot be taken in, with the reason: {@link #getMessage()} in English for the log and the MCP server,
 * {@link #getLocalizedMessage()} in the language of the user interface.
 *
 * @since 2.1.7
 */
public class ImageImportException extends IOException {

    /** Why an image cannot be taken in. */
    public enum Reason {
        /** The content is no format MoodFrame reads. */
        UNSUPPORTED,
        /** The file is damaged, missing, or uses a variant that is not supported. */
        UNREADABLE,
        /** The image has more than {@link ImageImport#MAX_PIXELS} pixels or the file more than 100 MB. */
        TOO_LARGE,
        /** An HEIC or AVIF, for which this system has no converter or its converter no decoder. */
        CODEC_MISSING
    }

    private final Reason reason;
    private final String fileName;

    /**
     * Creates the exception.
     *
     * @param reason   why the image cannot be taken in
     * @param fileName the name of the file, for the message
     * @param cause    the failure behind it, null for none
     */
    public ImageImportException(Reason reason, String fileName, Throwable cause) {
        super(reason.name(), cause);
        this.reason = reason;
        this.fileName = fileName;
    }

    /**
     * Gets the reason.
     *
     * @return why the image cannot be taken in
     */
    public Reason reason() {
        return reason;
    }

    @Override
    public String getMessage() {
        return text(Locale.ENGLISH);
    }

    @Override
    public String getLocalizedMessage() {
        return text(I18nManager.getCurrentLocale());
    }

    /*  The message of the reason; a missing codec names what to install on this system  */
    private String text(Locale locale) {
        String key = switch (reason) {
            case UNSUPPORTED -> "error.image.unsupported";
            case UNREADABLE -> "error.image.unreadable";
            case TOO_LARGE -> "error.image.too.large";
            case CODEC_MISSING -> "error.image.codec." + ImageImport.platform();
        };
        return I18nManager.getTextIn(locale, key, fileName, ImageImport.MAX_PIXELS / 1_000_000, ImageFormat.NAMES);
    }
}
