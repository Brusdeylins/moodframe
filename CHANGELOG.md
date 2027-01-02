# Changelog

All notable changes to this project will be documented in this file.

## Unreleased

### IMPROVEMENT
- Windows on ARM: an installed Intel version, which the automatic update keeps, points to the faster version for ARM
  behind the version number and tells how to switch
- The full view needs far less CPU while the colors of its frame turn; all animations now run at the rate of the
  screen instead of as fast as possible

## 2.1.17 (2027-01-02)

### FEATURE
- Windows on ARM: MoodFrame runs natively there; the installer picks the right version. Videos open in the video player
  of Windows, as JavaFX has no video support on this system

### IMPROVEMENT
- Brainstorm: the window no longer blocks the main window, both can be used side by side; the button "Brainstorm"
  brings the open window back to the front
- MoodFrame runs on Java 25 and JavaFX 25

## 2.1.16 (2027-01-02)

### BUGFIX
- Windows: the settings and the API keys are saved again; every save failed there, as the new `config.properties` was
  put in place while it was still open, so all changes were lost on exit

## 2.1.15 (2027-01-02)

### FEATURE
- MCP: `analyze_video` lets Google Gemini watch a public YouTube video, or a part of it, and returns the answer to a
  question and the facts with their times; without an API key of Gemini it tells so and contacts nobody

## 2.1.14 (2027-01-02)

### FEATURE
- Brainstorm: the assistant generates the draft in the background on request: it asks how many images (1 to 4), they
  appear in the open chat of the main window, and the Brainstorm window stays open for the next image
- MCP: `list_brainstorms` and `get_brainstorm` read a brainstorm with its messages, facts and draft, to go on with it
  in Claude; they only read

### IMPROVEMENT
- Brainstorm: the chat tells what was taken over on "Adopt" and on a generation in the background (model, mood,
  building blocks, frame, format, saved images); the assistant and `get_brainstorm` read it at that point of the chat
- Brainstorm: telling the assistant to adopt the draft (e.g. "adopt" or a "yes" to its offer) works like the button
  "Adopt": the draft goes to the main window and the Brainstorm window closes

### BUGFIX
- The settings and the camera dialog have a fixed size and can no longer be maximized: on Windows their right border
  did not fit then

## 2.1.13 (2027-01-02)

### IMPROVEMENT
- The Gemini settings tell that Nano Banana and Google Search need a Google project with billing enabled, with a link
  to set it up
- An exceeded limit of Google Gemini (HTTP 429) tells its cause in the connection test, the brainstorm and the
  generation: a project on the free tier, the daily limit, the time to wait, or the reason of Google
- The result of the Gemini connection test wraps instead of being cut off

## 2.1.12 (2026-12-24)

### FEATURE
- MCP: `generate` and `get_capabilities` tell which of the models to choose from make a transparent background and how
  (`transparentBackground`, not the prompt), or that it needs a key of Google Gemini; the errors of a model without it
  and of a model whose provider has no key tell the same

### IMPROVEMENT
- A transparent image attached as the only one switches "Transparent background" on for Nano Banana 3, and off again
  once it is gone; a saved image (e.g. a logo) does not, and the switch can still be changed
- The progress circle of an attached image is larger, replaces the hint of the empty square and stays until the image
  shows
- The attachment keeps the original image: another model makes the copy to send anew of it, within the limit of its
  provider (FLUX 10 MB, Google Gemini 20 MB, OpenAI 50 MB), instead of removing the images or keeping a smaller copy

### BUGFIX
- Selected text in the input fields (prompt, chat, dialogs) shows clearly in all themes
- A transparent image above 10 MB can be attached and sent with Google Gemini (up to 20 MB) and OpenAI (up to 50 MB)
  instead of vanishing without a message; an attachment that cannot be used now shows one

## 2.1.11 (2026-12-11)

### BUGFIX
- "Upscale" of a transparent image (full view and MCP `upscale`) no longer fails at Gemini and keeps the
  transparency; a refused Gemini request shows Gemini's reason instead of "Invalid image"

## 2.1.10 (2026-12-11)

### FEATURE
- MCP: `cut_out` and `upscale` order "Cut out" and "Upscale" of the full view (Nano Banana 3, a new entry in the chat
  of the image), `preview_image_action` tells their resolution and cost without any request; `get_capabilities` lists
  them with their cost per resolution under `imageActions`
- MCP: `get_entry` tells the `params` an order sent (Google Search, image search, transparent background, thinking
  level; empty for an entry from before) and the `action` with its source image, `get_chat` the action of each entry

### BUGFIX
- MCP: `generate` and `preview_generation` refuse `imageSearch` without `googleSearch` instead of silently running no
  search at all
- MCP: the description of `params` tells that `googleSearch`, `imageSearch` and `transparentBackground` are off
  without a value; the choices of the generation panel do not apply to MCP orders
- MCP: `get_image` returns the preview of a transparent image as PNG with its alpha channel instead of a JPEG on white
- MCP: `generate` and `preview_generation` no longer take or change the FLUX sliders of the main window (safety
  tolerance, guidance, steps): a missing value takes the default of the provider, which `get_capabilities` lists, and
  a safety tolerance lowered by BFL for an MCP order no longer moves the slider
- MCP: `generate` without `thinkingLevel` sends `medium`, the default `get_capabilities` lists, instead of none; with
  reference or saved images it sends no thinking level, as the generation panel does, and `generate` and
  `preview_generation` refuse an explicit `thinkingLevel` there; no Gemini request with input images carries one

## 2.1.9 (2026-12-09)

### FEATURE
- Models: Nano Banana 3 (Gemini) at 1K, 2K, 4K and 8K, with the extended aspect ratios, up to 14 reference images and
  the reasoning levels Minimal, Medium (default) and High
- Models: Nano Banana 2 and Nano Banana 2 Lite are deprecated; a saved default, "Reuse", the brainstorm and the MCP
  `generate` tool order the matching Nano Banana 3 resolution instead, old entries keep their model
- Gemini: "Image search" next to Google Search lets Nano Banana 3 also take web images as references; both cost
  $0.014 per request with Nano Banana 3
- Gemini: "Transparent background" makes Nano Banana 3 deliver a PNG with alpha; the full view shows it over a
  checkerboard, thumbnails over the background of the theme, the download keeps the file as it is
- Full view: "Cut out" frees the subject on a transparent background and "Upscale" enlarges the image to 2K, 4K or
  8K, both with Nano Banana 3 and a Gemini API key; the entry shows the action and "Reuse" takes it over with its
  source image of the library, at the resolution the full view allows for it; both are also offered in the full view
  opened from the images view, into the chat of the image shown, and show their tooltip, enabled and disabled;
  "Cut out" is disabled for an image cut out already, "Upscale" keeps the transparency of a transparent image
- MCP: `generate` takes `transparentBackground` and `imageSearch`, `thinkingLevel` takes minimal, medium and high

### IMPROVEMENT
- Images: an 8K image is decoded in the full view only at the size of the screen, at full size only beyond the fit
  and released again; images up to 8192 x 8192 pixels are taken in

## 2.1.8 (2026-12-03)

### IMPROVEMENT
- Attachments and Mood from image: while an image is taken in (HEIC/AVIF conversion, shrinking to the limit of the
  provider, reading the clipboard), the slot resp. the image area shows a progress circle in the accent color, only
  after a short delay and then without flashing
- Attachments: an attached image being replaced stays dimmed until the new one is in, and stays if that fails
- Attachments: while an image is taken in, file, drop, paste, "Saved" (also from its manage dialog), the edit pencil,
  the full "Reuse" and "Adopt" of the brainstorm take nothing, and nothing can be sent; Mood from image cannot be
  applied meanwhile
- Attachments: a model change that takes no images or leaves no room for the image drops the running import, as does
  closing Mood from image

## 2.1.7 (2026-12-02)

### IMPROVEMENT
- Images: every place that takes an image (attachments by file, drag and drop, clipboard, the edit pencil and
  "Reuse", saved images, Mood from image, the MCP arguments `referenceImages` and `image`) reads PNG, JPEG, WebP,
  SVG, GIF, TIFF and BMP, and HEIC/HEIF and AVIF (iPhone photos) through the codec of the system: on macOS (AVIF
  from macOS 13), on Windows with the HEIF and HEVC extensions of the Microsoft Store, on Linux with `heif-dec` (or
  `heif-convert`) of libheif and its decoder plugins; a missing decoder asks for its installation instead of calling
  the file damaged; the format is told by the content, not by the name; an image is converted once when it comes
  in: PNG and JPEG stay as they are, an SVG becomes a PNG with its transparency (long edge 2048 px), a photo a JPEG,
  everything else a PNG
- Images: a photo taken upright stands upright (Exif orientation); a CMYK JPEG (print logos, stock images) is
  converted to RGB with its color profile; an image that cannot be read, is too large (over 64 megapixels or
  100 MB) or needs a missing codec is refused with a message in the chosen language that names the reason and what
  to install
- Clipboard: an image file copied in the Finder or the Explorer is pasted as the file, an SVG as its picture

### BUGFIX
- Attachments and saved images: a WebP file no longer fails with "Cannot read image file"; saved WebP images, and
  saved photos stored lying, are converted once at the start, so they show their preview and can be attached
- Gemini: a reference image is sent with its real type instead of always as PNG

## 2.1.6 (2026-11-28)

### FEATURE
- Saved images: besides name and description, a saved image has an optional prompt instruction (e.g. "Show the
  lettering in white on a dark background"); an order that sends the image adds it to the prompt as a line
  `Image <n>: <instruction>` for its position, so the instructions of several images never mix; edited in the dialogs
  of the saved images, shown in their tooltips, found by their search and kept by export, import and trash; MCP
  (`list_saved_images`, `generate`, `preview_generation`) and the brainstorm see it

## 2.1.5 (2026-11-28)

### BUGFIX
- MCP: the command in the settings registers the server for the user (`--scope user`), so every Claude Code session
  sees it, not only the one in the directory where the command ran

## 2.1.4 (2026-11-19)

### FEATURE
- Saved images: logos, word marks or product photos are saved once with a name and a description and attached again
  from the list "Saved" above the attachments; a bookmark on an attachment saves it, the gear icon manages them
  (rename, description, favorite, show in Finder, trash and restore); a chat entry remembers its saved images, so
  "Reuse" attaches them again; MCP: `list_saved_images` and the argument `savedImages` of `generate`
- Brainstorm: the assistant looks up all moods, frames and saved images with its own tools instead of a long list in
  its prompt, proposes a stored mood or frame and, by their description, saved images to attach
- Brainstorm: the result column shows the groups Mood and Frame as the right panel of the main window, with a checkbox
  per value to adopt; proposed saved images are ticked only as far as the target model takes images

### IMPROVEMENT
- Export and import of the settings include the saved images

### BUGFIX
- Attachments: removing the first image no longer leaves an empty square in front; a model with fewer images keeps the
  images that fit
- Brainstorm: a resolution the assistant proposes for a video model is adopted with its variant

## 2.1.3 (2026-11-19)

### IMPROVEMENT
- Architecture: the code is restructured into clear layers (user interface, services, repositories, database), one
  package per image provider, documented decisions in `docs/ARCHITECTURE.md` and rules that the tests enforce; the
  database is written off the UI thread, so the window stays responsive while an AI agent works through MCP
- The whole window follows a change of the language (provider switches, "None" choices, brainstorm window, tooltips)
  and shows amounts in the format of the chosen language
- MCP: every answer is English (model names, the trash list, the names `mood_from_image` gives)
- Smaller download: the unused web engine of JavaFX is no longer bundled

### BUGFIX
- Generation: an image that fails (refused or timed-out request, failed download or file write, failed video) costs
  nothing and the entry settles instead of keeping its estimated cost
- Generation: a cancel right after sending sends nothing to the provider; deleting a running entry, image or chat
  cancels or settles its generation first, books the real cost and the entry no longer comes back; restoring an image
  while its entry still generates keeps the images still to come
- Trash: an image that arrives after its chat went to the trash leaves no file behind; the cleanup never removes an
  item that was restored in the meantime; the trash counts only real images
- The app follows the theme of the system until a theme is chosen in the settings
- With OpenAI as the only provider the status bar no longer reports a missing API key; the hints name the provider
  whose key is missing; the seed field follows the chosen model
- The start no longer switches Google Gemini on against the choice of the user
- Settings: the reset turns prompt upsampling off; a settings file without model defaults gets those of a fresh
  installation (1 image, safety tolerance 2)
- New chats are named in the chosen language with the next free number
- Brainstorm: closing and reopening the window during an answer no longer runs two answers of one session at once;
  the automatic name no longer overwrites a rename
- A generation updates only the card of its entry instead of rebuilding all visible cards
- Quitting saves the window layout even if a service failed to start
- Right panel: the model follows the resolution of the frame, also when it was set elsewhere (reused entry,
  attachments, saved choice); Nano Banana Pro makes 4K for a 4K frame instead of 2K, and reusing an entry from before
  the frames were stored takes the resolution of its model

## 2.1.2 (2026-11-17)

### IMPROVEMENT
- Right panel: the edit pencil of an image unfolds the group Generation with the attached image and folds Mood and
  Frame, like a click on its title; the paperclip, drag and drop and paste leave the groups as they are
- Brainstorm with OpenAI: researches with the built-in web search of the OpenAI Responses API; Settings check the web
  search together with the language model and with every connection test, a language model without web search
  stays chosen for the other chat features (e.g. the mood analysis)
- Every program start checks each account in the background: connection, language model and web search of OpenAI
  and Google, the connection of BFL; the hint of the API key display in the status bar shows the result per account
  with the reason of a failure; a check that fails for the moment (no network, timeout, HTTP 429 or 5xx) keeps the
  last result; a disabled account gets its connection checked only, and with OpenAI as the only provider in use
  Google and BFL are not contacted at the start
- The brainstorm is offered only with an account that has a language model and a web search; the hint of a disabled
  brainstorm button names the reason. After the update, an account is offered as soon as the first program start
  with network has checked it

## 2.1.1 (2026-11-16)

### IMPROVEMENT
- Status bar: the hints on memory and images appear after half a second, stay while the pointer rests on them and
  follow the new values
- Downloaded images and videos are named by their chat and creation time, like a macOS screenshot:
  "Lighthouse series 2026-11-16 17.36.17.png"; umlauts and other letters of the chat name stay, an existing file is
  kept and the copy numbered
- MCP: the new tool `download_image` copies an image or video like the download button, into the Downloads folder or
  another one; `get_image`, `get_entry` and `generate` tell the file name the download button gives each image
- New images in the library are named "moodframe_..." with a readable model name like "nano-banana-2" instead of
  "flux_..."; existing files keep their name
- Large preview: a frame in the colors of the logo, with a soft glow, marks the edges of every image and video, also
  of dark ones; its colors slowly turn around the image (Settings → Appearance switches the motion off)
- Large preview: a dark stage in all themes, also in the light ones, like in photo programs; the app behind it only
  shows faintly instead of distracting from the image
- Large preview: every button lies on a round dark surface, so it shows on white, black and colorful images alike
- Large preview: zoomed in, the image pans up to its edges, where the frame shows that the edge is reached
- Large preview: the buttons at the top keep the same distance from the sides as the arrows and stand right above
  them

### FIX
- Status bar: symbol and text of each display share one hint, which no longer jumps between them and shows in the
  font size of all other hints; the API key display explains its state in its hint
- Light themes: the hints of the buttons in the full view and on the bar over an image show dark text instead of
  white text on a light background
- Large preview: a smaller window fits the image and the video anew, so the buttons no longer cover them; zoomed in,
  the zoom stays
- Large preview: in a small window, also one shrunk from a large size, all buttons lie inside it again instead of
  being cut off at the sides
- Large preview: the frame lies right at the edge of the image and the video, without a dark seam of a pixel in
  between, also zoomed in, panned and on Retina screens
- Large preview: image and video keep the same distance from the buttons on all four sides, fitted and zoomed in;
  panned up to an edge, the image stops at that distance instead of running under the arrows

## 2.1.0 (2026-11-16)

### FEATURE
- MCP server: AI agents on your computer, like Claude Code, read and change the library and generate images
  (Settings → MCP, local only, with a token); entries made by an agent carry an "MCP" badge
- Camera dialog like a real camera: sliders for focal length, aperture, shutter and ISO, camera types with a fixed
  lens or automatic set them read-only, contradicting settings are locked with the reason
- New lens "Shift (Architecture)" next to "Tilt-Shift (Miniature)"
- New example images in the camera dialog: one scene for every setting, in double resolution
- Linux: MoodFrame notices a new version itself; all systems show "update available" next to the version
- Arch Linux: AUR package moodframe-bin

### IMPROVEMENT
- Camera texts rewritten and checked against photography, so every setting shows in the image; edits of a
  reference image get their own lead sentence
- Right panel: one group open at a time, each with a summary and a colored line; the panel is wider so the lists fit
- Generation group: folded it shows count, model and attachments; the model and its parameters come first
- Camera dialog: the stage is called "Lens", the example image shows only while you point at or change a value, the
  preview follows aperture and tilt-shift
- Theme: dark when the system reports nothing; light and dark detected on Linux
- Video: when JavaFX cannot play a clip, MoodFrame offers the system player and says what to install
- JavaFX 23: videos also play with ffmpeg 7

### FIX
- FLUX images show their price instead of $0; older FLUX entries are filled in once with the list price
- Dialog buttons follow the language of the app instead of the system's
- The edit and lock buttons of a building block no longer stay visible after a click
- `preview_generation` shows the prompt with the lead sentence for reference images; a failed generation reports
  its error

## 2.0.1 (2026-11-14)

### IMPROVEMENT
- The groups in the right panel keep a gap to its scroll bar

### FIX
- A successful test of the BFL key now enables BFL, so its models appear without a restart
- FLUX: the safety tolerance defaults to 2; if the BFL account allows less than requested, the generation is retried
  with the approved maximum instead of failing

## 2.0.0 (2026-11-14)

### FEATURE
- First public version of MoodFrame
- Moods: style, atmosphere, light, color palette and camera as building blocks, each lockable, saved as named moods,
  with 17 base moods
- Camera building block with a visual settings dialog and an example image for every stage; only stages with a
  visible effect remain
- Texts of the base building blocks tuned against test images
- Mood from image: colors, atmosphere, style, light and camera derived from a picture
- Camera also in chat entries, in Brainstorm and in "Mood from image"
- Frames: target aspect ratios and resolutions saved as named frames, with 7 base frames; every model takes its
  closest format and resolution
- Right panel in foldable groups Mood, Frame and Generation; the chat and mood list shows the cloud through
- Each chat entry remembers its mood and frame; "Apply mood" from an entry
- Sidebar shows chats, moods or frames; a mood or frame lists all its images across chats
- Brainstorm knows moods and blocks, builds the setting and defines several images per chat in rounds
- One trash for chats, images, building blocks, moods and frames
- Favorites: a star in the lists of moods, frames and building blocks puts an entry on top, also by right-click
- Chat entries with badges for mood, frame and model, image actions and image size on hover
- Images view: all images of a chat as a grid with a size slider, sharp thumbnails on Retina screens
- "Use mood" takes the stored mood of an own image, without an image analysis
- Chats and brainstorms sorted by drag and drop
- YouTube videos in Brainstorm, formatted answers in the Brainstorm chat
- Base frames with English names, like moods and building blocks
- New app icon after Apple's macOS template
- Installers from https://moodframe.art/download, updates are checked on every launch
