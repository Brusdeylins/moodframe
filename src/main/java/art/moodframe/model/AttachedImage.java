package art.moodframe.model;

import java.io.File;

/**
 * Represents an image attachment for image-to-image editing workflows.
 * 
 * <p>This model contains the image file reference, metadata, and the Base64 encoded
 * data required for API transmission to BFL FLUX models that support image attachments.</p>
 * 
 * @since 1.0.0
 */
public class AttachedImage {

    private File imageFile;
    private String fileName;
    private String mimeType;
    private long fileSizeBytes;
    private int width;
    private int height;
    private String base64Data;
    private File sourceFile;
    private File originFile;
    private String savedImageId;
    private boolean temporary;
    private long maxFileSize;
    private boolean transparent;

    /**
     * Creates a new AttachedImage instance.
     * 
     * @param imageFile the source image file
     * @param fileName the original filename
     * @param mimeType the MIME type (e.g., "image/png", "image/jpeg")
     * @param fileSizeBytes the file size in bytes
     * @param width the image width in pixels
     * @param height the image height in pixels
     * @param base64Data the Base64 encoded image data for API transmission
     */
    public AttachedImage(File imageFile, String fileName, String mimeType, 
                        long fileSizeBytes, int width, int height, String base64Data) {
        this.imageFile = imageFile;
        this.fileName = fileName;
        this.mimeType = mimeType;
        this.fileSizeBytes = fileSizeBytes;
        this.width = width;
        this.height = height;
        this.base64Data = base64Data;
    }
    
    /**
     * Creates a new AttachedImage from a file with automatic metadata extraction.
     * Base64 encoding must be set separately using setBase64Data().
     * 
     * @param imageFile the source image file
     */
    public AttachedImage(File imageFile) {
        this.imageFile = imageFile;
        this.fileName = imageFile.getName();
        this.fileSizeBytes = imageFile.length();
        
        // Determine MIME type from file extension
        String extension = getFileExtension(fileName).toLowerCase();
        this.mimeType = switch (extension) {
            case "png" -> "image/png";
            case "jpg", "jpeg" -> "image/jpeg";
            default -> "image/jpeg"; // Default fallback
        };
    }
    
    /**
     * Gets the source image file.
     * 
     * @return the image file
     */
    public File getImageFile() {
        return imageFile;
    }
    
    /**
     * Sets the source image file.
     * 
     * @param imageFile the image file
     */
    public void setImageFile(File imageFile) {
        this.imageFile = imageFile;
        if (imageFile != null) {
            this.fileName = imageFile.getName();
            this.fileSizeBytes = imageFile.length();
        }
    }
    
    /**
     * Gets the original filename.
     * 
     * @return the filename
     */
    public String getFileName() {
        return fileName;
    }
    
    /**
     * Sets the filename.
     * 
     * @param fileName the filename
     */
    public void setFileName(String fileName) {
        this.fileName = fileName;
    }
    
    /**
     * Gets the MIME type.
     * 
     * @return the MIME type (e.g., "image/png")
     */
    public String getMimeType() {
        return mimeType;
    }
    
    /**
     * Sets the MIME type.
     * 
     * @param mimeType the MIME type
     */
    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }
    
    /**
     * Gets the file size in bytes.
     * 
     * @return the file size
     */
    public long getFileSizeBytes() {
        return fileSizeBytes;
    }
    
    /**
     * Sets the file size in bytes.
     * 
     * @param fileSizeBytes the file size
     */
    public void setFileSizeBytes(long fileSizeBytes) {
        this.fileSizeBytes = fileSizeBytes;
    }
    
    /**
     * Gets the image width in pixels.
     * 
     * @return the width
     */
    public int getWidth() {
        return width;
    }
    
    /**
     * Sets the image width in pixels.
     * 
     * @param width the width
     */
    public void setWidth(int width) {
        this.width = width;
    }
    
    /**
     * Gets the image height in pixels.
     * 
     * @return the height
     */
    public int getHeight() {
        return height;
    }
    
    /**
     * Sets the image height in pixels.
     * 
     * @param height the height
     */
    public void setHeight(int height) {
        this.height = height;
    }
    
    /**
     * Gets the Base64 encoded image data for API transmission.
     * 
     * @return the Base64 encoded data, or null if not yet encoded
     */
    public String getBase64Data() {
        return base64Data;
    }
    
    /**
     * Sets the Base64 encoded image data.
     * 
     * @param base64Data the Base64 encoded data
     */
    public void setBase64Data(String base64Data) {
        this.base64Data = base64Data;
    }
    
    /**
     * Gets the image as imported, in full quality, before a copy within the limits of the provider was made of it.
     *
     * @return the image as imported, the image file itself if it was not shrunk
     */
    public File getSourceFile() {
        return sourceFile != null ? sourceFile : imageFile;
    }

    /**
     * Sets the image as imported, of which the image file is a copy within the limits of the provider.
     *
     * @param sourceFile the image as imported
     */
    public void setSourceFile(File sourceFile) {
        this.sourceFile = sourceFile;
    }

    /**
     * Gets the file the image was attached from, e.g. an image of the library, of which the image as imported and
     * the image file may be converted or shrunk copies.
     *
     * @return the file attached, null if not known
     * @since 2.1.9
     */
    public File getOriginFile() {
        return originFile;
    }

    /**
     * Sets the file the image was attached from.
     *
     * @param originFile the file attached
     * @since 2.1.9
     */
    public void setOriginFile(File originFile) {
        this.originFile = originFile;
    }

    /**
     * Gets the saved image of the library the attachment shows, see {@link SavedImage}.
     *
     * @return its id, null for an image that is not saved
     */
    public String getSavedImageId() {
        return savedImageId;
    }

    /**
     * Sets the saved image of the library the attachment shows.
     *
     * @param savedImageId its id, null for an image that is not saved
     */
    public void setSavedImageId(String savedImageId) {
        this.savedImageId = savedImageId;
    }

    /**
     * Tells if MoodFrame wrote the image as imported (converted or pasted), so it goes once the attachment is let go.
     *
     * @return true for a file of MoodFrame, false for a file of the user, which stays
     */
    public boolean isTemporary() {
        return temporary;
    }

    /**
     * Sets whether MoodFrame wrote the image as imported (converted or pasted).
     *
     * @param temporary true for a file of MoodFrame, false for a file of the user
     */
    public void setTemporary(boolean temporary) {
        this.temporary = temporary;
    }

    /**
     * Gets the file size limit the image file was made for, see {@link #getSourceFile()}.
     *
     * @return the limit in bytes
     * @since 2.1.12
     */
    public long getMaxFileSize() {
        return maxFileSize;
    }

    /**
     * Sets the file size limit the image file was made for.
     *
     * @param maxFileSize the limit in bytes
     * @since 2.1.12
     */
    public void setMaxFileSize(long maxFileSize) {
        this.maxFileSize = maxFileSize;
    }

    /**
     * Tells if the image has transparent pixels, as read when it was attached in the main window.
     *
     * @return true for a transparent image
     * @since 2.1.12
     */
    public boolean isTransparent() {
        return transparent;
    }

    /**
     * Sets whether the image has transparent pixels.
     *
     * @param transparent true for a transparent image
     * @since 2.1.12
     */
    public void setTransparent(boolean transparent) {
        this.transparent = transparent;
    }

    /**
     * Checks if the attachment is ready for API transmission.
     * 
     * @return true if Base64 data is available
     */
    public boolean isReadyForTransmission() {
        return base64Data != null && !base64Data.trim().isEmpty();
    }
    
    /**
     * Gets a human-readable file size string.
     * 
     * @return formatted file size (e.g., "2.5 MB")
     */
    public String getFormattedFileSize() {
        if (fileSizeBytes < 1024) {
            return fileSizeBytes + " B";
        } else if (fileSizeBytes < 1024 * 1024) {
            return String.format("%.1f KB", fileSizeBytes / 1024.0);
        } else {
            return String.format("%.1f MB", fileSizeBytes / (1024.0 * 1024.0));
        }
    }
    
    /**
     * Gets the image dimensions as a formatted string.
     * 
     * @return dimensions string (e.g., "1024x768")
     */
    public String getFormattedDimensions() {
        return width + "x" + height;
    }
    
    /**
     * Checks if the MIME type is supported.
     * 
     * @return true if MIME type is PNG or JPEG, the formats every image is taken in as
     */
    private boolean isMimeTypeSupported() {
        return mimeType != null && (
            mimeType.equals("image/png") ||
            mimeType.equals("image/jpeg")
        );
    }
    
    /**
     * Validates the attachment for API compatibility; the file size limit depends on the provider, so whoever creates
     * the attachment keeps it (see {@link ApiProvider#getMaxFileSize()}).
     * 
     * @return true if the attachment is valid for API transmission
     */
    public boolean isValid() {
        return imageFile != null && 
               imageFile.exists() && 
               isMimeTypeSupported() &&
               width > 0 && 
               height > 0;
    }
    
    /**
     * Extracts file extension from filename.
     * 
     * @param fileName the filename
     * @return the file extension without the dot
     */
    private String getFileExtension(String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            return "";
        }
        int lastDotIndex = fileName.lastIndexOf('.');
        if (lastDotIndex == -1 || lastDotIndex == fileName.length() - 1) {
            return "";
        }
        return fileName.substring(lastDotIndex + 1);
    }
    
    @Override
    public String toString() {
        return String.format("AttachedImage{fileName='%s', size=%s, dimensions=%s, mimeType='%s', ready=%s}", 
                           fileName, getFormattedFileSize(), getFormattedDimensions(), 
                           mimeType, isReadyForTransmission());
    }
}