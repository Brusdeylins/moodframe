/*  moodframe.art: language switch, mood tabs, install tabs for the detected system, copy buttons, and the
    version of the latest GitHub release (the page works without this script, in English, without a version number)  */
"use strict"

const REPO = "Brusdeylins/moodframe"
const DOWNLOAD = "https://moodframe.art/download/"

const TEXT = {
    en: {
        "nav.overview": "Overview", "nav.mood": "Mood", "nav.frame": "Frame", "nav.camera": "Camera", "nav.brainstorm": "Brainstorm", "nav.models": "Models", "nav.more": "More", "nav.install": "Install",
        "hero.eyebrow": "Desktop studio for AI images",
        "hero.claim": "The mood sets how an image feels, the frame its shape and size. One app for FLUX, Nano Banana, OpenAI and any compatible image API.",
        "hero.install.mac": "Install for macOS", "hero.install.windows": "Install for Windows",
        "hero.install.linux": "Install for Linux", "hero.install.other": "Install",
        "hero.github": "View on GitHub",
        "overview.title": "One studio, every image model",
        "overview.lead": "Everything in one window. The chapters below go into the details.",
        "overview.alt": "The MoodFrame main window with the library, the images, the prompt, and the groups Mood, Frame and Generation",
        "feature.library": "Library", "feature.library.1": "Chats, or all images", "feature.library.2": "of a mood or frame",
        "feature.library.full": "Chats, or all images of a mood or\u00a0frame",
        "feature.images": "Images", "feature.images.1": "view in detail, use as", "feature.images.2": "reference, or delete",
        "feature.images.full": "view in detail, use as reference, or\u00a0delete",
        "feature.prompt": "Prompt", "feature.prompt.1": "write what you want", "feature.prompt.2": "to see in the picture",
        "feature.prompt.full": "write what you want to see in the\u00a0picture",
        "feature.brainstorm": "Brainstorm", "feature.brainstorm.1": "develop ideas and prompts", "feature.brainstorm.2": "with an AI assistant",
        "feature.brainstorm.full": "develop ideas and prompts with an AI assistant",
        "feature.mood.1": "atmosphere, style, color,", "feature.mood.2": "light and camera",
        "feature.mood.full": "atmosphere, style, color, light and\u00a0camera",
        "feature.frame.1": "aspect ratio and resolution",
        "feature.generation": "Generation", "feature.generation.1": "model, number of images,", "feature.generation.2": "reference images and", "feature.generation.3": "Google grounding",
        "feature.generation.full": "model, number of images, reference images and Google grounding",
        "mood.title": "Switch the mood, keep the picture",
        "mood.lead": "One picture, five moods. A mood is made of lockable building blocks, or taken from any picture you drop in.",
        "mood.panel": "Mood settings in MoodFrame:",
        "mood.caption": "Vintage Film is generated from a prompt; the other four use it as reference image (Edit). Nano\u00a0Banana\u00a0Pro.",
        "mood.golden.name": "Vintage Film",
        "mood.fog.name": "Quiet Morning",
        "mood.noir.name": "Sci-Fi Cinema",
        "mood.bw.name": "Film Noir",
        "mood.wild.name": "Wild North",
        "frame.title": "Say the format once",
        "frame.lead": "A frame is a target aspect ratio and resolution, saved by name.",
        "frame.text": "Every model takes its closest aspect ratio and resolution, and the app shows which one before you generate.",
        "frame.target": "Frame: Presentation · 16:9 · 2K", "frame.model": "Model", "frame.gets": "Gets",
        "frame.exact": "exact", "frame.closest": "closest",
        "frame.point.saved": "Saved frames for your recurring formats", "frame.point.group": "Group your library by frame",
        "camera.title": "Think like a photographer",
        "camera.lead": "Choose camera type, lens, aperture, shutter, ISO, perspective and shot size like on a real camera. <b>Mood</b>Frame turns them into words every image model understands.",
        "camera.point.result": "Every setting describes what a photographer would see: f/1.4 blurs front and back, 1/4000\u00a0s freezes the water, 14\u00a0mm shows far more of the\u00a0surroundings.",
        "camera.point.examples": "An example image for every stage, all of the same scene,<br>so you see exactly what\u00a0changes.",
        "camera.point.locks": "Settings that contradict each other are locked with the reason;<br>a camera with a fixed lens, like an action cam, sets it for you.",
        "camera.point.preview": "A preview shows field of view, focus and camera height,<br>the finished prompt sits right\u00a0below.",
        "brainstorm.title": "From a rough idea to a finished prompt",
        "brainstorm.lead": "A guided chat with Gemini or an OpenAI-compatible model works out the scene with you.",
        "brainstorm.step1": "Describe your idea", "brainstorm.step1.text": "A sentence is enough, or a link to a YouTube\u00a0video.",
        "brainstorm.step2": "Answer a few questions", "brainstorm.step2.text": "The assistant asks back, researches the web and checks the facts.",
        "brainstorm.step3": "Adopt the draft", "brainstorm.step3.text": "Prompt, mood, frame, model, resolution and saved images go to the main window with one click. Or the assistant generates 1 to 4 images in the background while you go on\u00a0chatting.",
        "brainstorm.step4": "Next round", "brainstorm.step4.text": "Ask for the next image: one chat can plan a whole\u00a0series.",
        "brainstorm.point.blocks": "Knows your moods, building blocks, frames and saved images (by their\u00a0description)",
        "brainstorm.point.video": "Watches the YouTube videos you link, in the time range you choose\u00a0(Gemini)",
        "brainstorm.point.sessions": "Every brainstorm is kept, several run side by\u00a0side",
        "models.title": "Bring your own API key",
        "models.lead": "Three providers in one app. Your keys stay on your machine, encrypted.",
        "models.gemini": "Nano Banana 3 · Nano\u00a0Banana\u00a0Pro · Omni\u00a0video\u00a0·\u00a0Brainstorm", "models.openai": "OpenAI or your own compatible\u00a0gateway · Brainstorm\u00a0(with\u00a0web\u00a0search)",
        "models.billing": "Google Gemini needs a Google project with billing enabled: the free tier includes neither Nano Banana nor Google\u00a0Search.",
        "more.title": "And there's more", "more.lead": "The details that make everyday work easier.",
        "more.combine": "Combine and edit", "more.combine.text": "Attach up to 14 images (depending on the model) for a collage, a combination or an edit with a new prompt or\u00a0mood.",
        "more.cutout": "Cut out and upscale", "more.cutout.text": "Free the subject on a transparent background or enlarge an image to up to 8K, right in the full view, with Nano\u00a0Banana\u00a03.",
        "more.saved": "Saved images", "more.saved.text": "Save a logo or a product photo once and attach it again with two clicks, with its own instruction for the prompt if you\u00a0like.",
        "more.formats": "Your image formats", "more.formats.text": "PNG, JPEG, WebP, SVG, GIF, TIFF and BMP, plus HEIC and AVIF photos through the codec of your\u00a0system.",
        "more.infographic": "Infographics", "more.infographic.text": "Brainstorm gathers the facts from the web or a YouTube video and lays them out as an infographic, with the frame Text in Image.",
        "more.video": "Video", "more.video.text": "Video clips with Gemini Omni, in the same chats as your images.",
        "more.costs": "Costs in view", "more.costs.text": "The price shows before you send, the costs per image and per chat\u00a0afterwards.",
        "more.trash": "One trash", "more.trash.text": "Chats, images, saved images, building blocks, moods and frames, all\u00a0restorable.",
        "more.share": "Share moods", "more.share.text": "Export your moods as a file and import them on another machine.",
        "more.themes": "Seven themes", "more.themes.text": "Light and dark, from Primer and Nord to Cupertino and Dracula.",
        "more.network": "Corporate networks", "more.network.text": "Proxy settings and your own root certificates, also for networks with TLS\u00a0inspection.",
        "more.mcp": "AI agents (MCP)", "more.mcp.text": "Agents like Claude Code read your library and brainstorms, edit moods and blocks, generate and edit images and watch YouTube videos through the built-in MCP server, local only and with a\u00a0token.",
        "ai.eyebrow": "Agentic Coding", "ai.title": "Written entirely by AI",
        "ai.lead": "Not one line of <b>Mood</b>Frame's code was typed by a human.",
        "ai.plan": "Planned together", "ai.plan.text": "A person plans every task together with the AI: what (function, UI and UX), how (architecture) and when it is done (the goals to reach).",
        "ai.agents": "Written by AI agents", "ai.agents.text": "The agents write the code with", "ai.agents.and": "and the", "ai.agents.fleet": "agent fleet and deliver the evidence that it is right: tests, an automated review and visual\u00a0checks.",
        "ai.accept": "Accepted on evidence", "ai.accept.text": "The person checks that evidence, not the code, and then tries the change live in the\u00a0app.",
        "ai.stat.code.value": "48,000", "ai.stat.code": "lines of Java code",
        "ai.stat.tests.value": "33,000", "ai.stat.tests": "lines of test code", "ai.stat.count.value": "1,236", "ai.stat.count": "automated tests",
        "install.title": "Up and running in a minute", "install.version": "Version",
        "install.free": "Free and open source (MIT).", "install.yours": "Your system",
        "install.mac.command": "Paste into a terminal: the command downloads <b>Mood</b>Frame, installs it in Applications and starts it. A download in the terminal carries no quarantine flag, so macOS opens the app right away, without the block on the first launch.",
        "install.mac.zip": "Or download the .zip:",
        "install.mac.notarized": "The app is not notarized by Apple, so macOS blocks the first launch: then click Open Anyway in System Settings → Privacy & Security.",
        "install.windows.button": "Download and install",
        "install.windows.text": "Runs the installer, which also keeps <b>Mood</b>Frame up to date. It picks the version for your processor, Intel/AMD or ARM; on ARM, videos open in the video player of Windows.",
        "install.windows.amd64": "Intel/AMD, also as", "install.windows.arm64": "ARM, also as",
        "install.linux.text": "For Debian and Ubuntu; updates come with apt.", "install.linux.other": "Other distributions:",
        "install.packaged": "Packaged with",
        "install.by": "by Hydraulic ·", "install.updates": "checks for updates on every launch and updates itself",
        "footer.built": "Built with Agentic Coding using", "footer.and": "and",
        "footer.changelog": "Changelog", "footer.releases": "Releases", "footer.imprint": "Imprint", "footer.privacy": "Privacy", "legal.back": "Back to moodframe.art",
        "copy": "Copy", "copied": "Copied"
    },
    de: {
        "nav.overview": "Überblick", "nav.mood": "Mood", "nav.frame": "Frame", "nav.camera": "Kamera", "nav.brainstorm": "Brainstorm", "nav.models": "Modelle", "nav.more": "Mehr", "nav.install": "Installieren",
        "hero.eyebrow": "Desktop-Studio für KI-Bilder",
        "hero.claim": "Die Mood bestimmt, wie ein Bild wirkt, der Frame Format und Auflösung. Eine App für FLUX, Nano Banana, OpenAI und jede kompatible Bild-API.",
        "hero.install.mac": "Für macOS installieren", "hero.install.windows": "Für Windows installieren",
        "hero.install.linux": "Für Linux installieren", "hero.install.other": "Installieren",
        "hero.github": "Auf GitHub ansehen",
        "overview.title": "Ein Studio für jedes Bildmodell",
        "overview.lead": "Alles in einem Fenster. Die Kapitel darunter gehen ins Detail.",
        "overview.alt": "Das Hauptfenster von MoodFrame mit Bibliothek, Bildern, Prompt und den Gruppen Mood, Frame und Generierung",
        "feature.library": "Bibliothek", "feature.library.1": "Chats oder alle Bilder", "feature.library.2": "nach Mood oder Frame",
        "feature.library.full": "Chats oder alle Bilder nach Mood oder Frame",
        "feature.images": "Bilder", "feature.images.1": "im Detail ansehen, als", "feature.images.2": "Referenz nutzen, löschen",
        "feature.images.full": "im Detail ansehen, als Referenz nutzen oder löschen",
        "feature.prompt": "Prompt", "feature.prompt.1": "schreiben, was du", "feature.prompt.2": "im Bild sehen willst",
        "feature.prompt.full": "schreiben, was du im Bild sehen\u00a0willst",
        "feature.brainstorm": "Brainstorm", "feature.brainstorm.1": "Ideen und Prompts", "feature.brainstorm.2": "mit KI entwickeln",
        "feature.brainstorm.full": "Ideen und Prompts mit KI\u00a0entwickeln",
        "feature.mood.1": "Atmosphäre, Stil, Farbe,", "feature.mood.2": "Licht und Kamera",
        "feature.mood.full": "Atmosphäre, Stil, Farbe, Licht und\u00a0Kamera",
        "feature.frame.1": "Format und Auflösung",
        "feature.generation": "Generierung", "feature.generation.1": "Modell, Anzahl der Bilder,", "feature.generation.2": "Referenzbilder und", "feature.generation.3": "Google-Grounding",
        "feature.generation.full": "Modell, Anzahl der Bilder, Referenzbilder und Google-Grounding",
        "mood.title": "Mood wechseln, Bild behalten",
        "mood.lead": "Ein Bild, fünf Moods. Eine Mood besteht aus sperrbaren Bausteinen oder entsteht aus einem Bild, das du hineinziehst.",
        "mood.panel": "Mood-Einstellungen in MoodFrame:",
        "mood.caption": "Vintage Film entstand aus einem Prompt, die anderen vier mit ihm als Referenzbild (Bearbeiten). Nano Banana Pro.",
        "mood.golden.name": "Vintage Film",
        "mood.fog.name": "Quiet Morning",
        "mood.noir.name": "Sci-Fi Cinema",
        "mood.bw.name": "Film Noir",
        "mood.wild.name": "Wild North",
        "frame.title": "Format einmal\u00a0festlegen",
        "frame.lead": "Ein Frame ist Seitenverhältnis plus Auflösung, gespeichert unter einem Namen.",
        "frame.text": "Jedes Modell nimmt das nächstliegende Seitenverhältnis und die nächstliegende Auflösung, die App zeigt beides vor dem Generieren an.",
        "frame.target": "Frame: Presentation · 16:9 · 2K", "frame.model": "Modell", "frame.gets": "Ergebnis",
        "frame.exact": "exakt", "frame.closest": "nächstliegend",
        "frame.point.saved": "Gespeicherte Frames für wiederkehrende\u00a0Formate", "frame.point.group": "Bibliothek nach Frame gruppieren",
        "camera.title": "Denken wie ein Fotograf",
        "camera.lead": "Kameratyp, Objektiv, Blende, Verschluss, ISO, Perspektive und Ausschnitt wählst du wie an einer echten Kamera. <b>Mood</b>Frame macht daraus Worte, die jedes Bildmodell versteht.",
        "camera.point.result": "Jede Einstellung beschreibt, was ein Fotograf im Bild erkennt: f/1.4 macht vorn und hinten unscharf, 1/4000\u00a0s friert das Wasser ein, 14\u00a0mm zeigt viel mehr von der Umgebung.",
        "camera.point.examples": "Ein Beispielbild für jede Stufe, alle von derselben Szene,<br>damit du genau siehst, was sich\u00a0ändert.",
        "camera.point.locks": "Einstellungen, die sich widersprechen, sind mit Begründung gesperrt;<br>eine Kamera mit festem Objektiv wie die Action Cam stellt es selbst ein.",
        "camera.point.preview": "Eine Vorschau zeigt Bildwinkel, Schärfe und Kamerahöhe,<br>der fertige Prompt steht direkt\u00a0darunter.",
        "brainstorm.title": "Von der vagen Idee zum fertigen Prompt",
        "brainstorm.lead": "Ein geführter Chat mit Gemini oder einem OpenAI-kompatiblen Modell arbeitet die Szene mit dir aus.",
        "brainstorm.step1": "Idee beschreiben", "brainstorm.step1.text": "Ein Satz genügt, oder ein Link zu einem Video auf\u00a0YouTube.",
        "brainstorm.step2": "Ein paar Fragen beantworten", "brainstorm.step2.text": "Der Assistent fragt nach, recherchiert im Web und prüft die\u00a0Fakten.",
        "brainstorm.step3": "Entwurf übernehmen", "brainstorm.step3.text": "Prompt, Mood, Frame, Modell, Auflösung und gespeicherte Grafiken gehen mit einem Klick ins Hauptfenster. Oder der Assistent generiert 1 bis 4 Bilder im Hintergrund, während du\u00a0weiterchattest.",
        "brainstorm.step4": "Nächste Runde", "brainstorm.step4.text": "Nach dem nächsten Bild fragen: Ein Chat kann eine ganze Serie planen.",
        "brainstorm.point.blocks": "Kennt deine Moods, Bausteine, Frames und gespeicherten Grafiken (über deren\u00a0Beschreibung)",
        "brainstorm.point.video": "Sieht sich verlinkte YouTube-Videos an, im gewählten Zeitbereich\u00a0(Gemini)",
        "brainstorm.point.sessions": "Jedes Brainstorming bleibt erhalten, mehrere laufen\u00a0nebeneinander",
        "models.title": "Mit deinem eigenen\u00a0API-Schlüssel",
        "models.lead": "Drei Anbieter in einer App. Deine Schlüssel bleiben verschlüsselt auf deinem Rechner.",
        "models.gemini": "Nano Banana 3 · Nano\u00a0Banana\u00a0Pro · Video\u00a0mit\u00a0Omni\u00a0·\u00a0Brainstorm", "models.openai": "OpenAI oder dein eigenes kompatibles\u00a0Gateway · Brainstorm\u00a0(mit\u00a0Websuche)",
        "models.billing": "Google Gemini braucht ein Google-Projekt mit aktivierter Abrechnung: Das kostenlose Kontingent enthält weder Nano Banana noch die\u00a0Google-Suche.",
        "more.title": "Und noch mehr", "more.lead": "Die Details, die den Alltag leichter machen.",
        "more.combine": "Kombinieren und bearbeiten", "more.combine.text": "Bis zu 14 Bilder anhängen (je nach Modell): für eine Collage, eine Kombination oder eine Bearbeitung mit neuem Prompt oder neuer\u00a0Mood.",
        "more.cutout": "Freistellen und hochskalieren", "more.cutout.text": "Das Motiv auf transparentem Hintergrund freistellen oder ein Bild auf bis zu 8K vergrößern, direkt in der Vollansicht, mit Nano\u00a0Banana\u00a03.",
        "more.saved": "Gespeicherte Grafiken", "more.saved.text": "Logo oder Produktfoto einmal speichern und mit zwei Klicks wieder anhängen, auf Wunsch mit eigener Anweisung für den\u00a0Prompt.",
        "more.formats": "Deine Bildformate", "more.formats.text": "PNG, JPEG, WebP, SVG, GIF, TIFF und BMP, dazu Fotos in HEIC und AVIF über den Codec deines\u00a0Systems.",
        "more.infographic": "Infografiken", "more.infographic.text": "Brainstorm sammelt die Fakten aus dem Web oder einem YouTube-Video und setzt sie als Infografik um, mit dem Frame Text\u00a0in\u00a0Image.",
        "more.video": "Video", "more.video.text": "Videoclips mit Gemini Omni, in denselben Chats wie deine Bilder.",
        "more.costs": "Kosten im Blick", "more.costs.text": "Der Preis steht vor dem Senden fest, danach die Kosten je Bild und je Chat.",
        "more.trash": "Ein Papierkorb", "more.trash.text": "Chats, Bilder, gespeicherte Grafiken, Bausteine, Moods und Frames, alles\u00a0wiederherstellbar.",
        "more.share": "Moods teilen", "more.share.text": "Moods als Datei exportieren und auf einem anderen Rechner\u00a0importieren.",
        "more.themes": "Sieben Themes", "more.themes.text": "Hell und dunkel, von Primer und Nord bis Cupertino und Dracula.",
        "more.network": "Firmennetze", "more.network.text": "Proxy und eigene Root-Zertifikate, auch für Netze mit TLS-Inspektion.",
        "more.mcp": "KI-Agenten (MCP)", "more.mcp.text": "Agenten wie Claude Code lesen deine Bibliothek und Brainstormings, bearbeiten Moods und Bausteine, generieren und bearbeiten Bilder und werten YouTube-Videos aus, über den eingebauten MCP-Server, nur lokal und mit\u00a0Token.",
        "ai.eyebrow": "Agentic Coding", "ai.title": "Komplett von KI geschrieben",
        "ai.lead": "Keine einzige Zeile Code von <b>Mood</b>Frame hat ein Mensch getippt.",
        "ai.plan": "Gemeinsam geplant", "ai.plan.text": "Ein Mensch plant jede Aufgabe zusammen mit der KI: was (Funktion, UI und UX), wie (Architektur) und wann sie fertig ist (die zu erreichenden\u00a0Ziele).",
        "ai.agents": "Von KI-Agenten geschrieben", "ai.agents.text": "Die Agenten schreiben den Code mit", "ai.agents.and": "und der", "ai.agents.fleet": "Agenten-Flotte und liefern den Nachweis, dass er stimmt: Tests, ein automatisches Review und\u00a0Sichtprüfungen.",
        "ai.accept": "Auf Nachweis abgenommen", "ai.accept.text": "Der Mensch prüft diesen Nachweis, nicht den Code, und testet die Änderung danach live in der App.",
        "ai.stat.code.value": "48.000", "ai.stat.code": "Zeilen Java-Code",
        "ai.stat.tests.value": "33.000", "ai.stat.tests": "Zeilen Testcode", "ai.stat.count.value": "1.236", "ai.stat.count": "automatische Tests",
        "install.title": "In einer Minute startklar", "install.version": "Version",
        "install.free": "Kostenlos und quelloffen (MIT).", "install.yours": "Dein System",
        "install.mac.command": "Im Terminal einfügen: Der Befehl lädt <b>Mood</b>Frame, installiert es unter Programme und startet es. Ein Download im Terminal trägt kein Quarantäne-Kennzeichen, deshalb öffnet macOS die App sofort, ohne die Sperre beim ersten Start.",
        "install.mac.zip": "Oder die .zip laden:",
        "install.mac.notarized": "Die App ist nicht von Apple notarisiert, deshalb blockiert macOS den ersten Start: dann in Systemeinstellungen → Datenschutz & Sicherheit auf „Dennoch öffnen“ klicken.",
        "install.windows.button": "Laden und installieren",
        "install.windows.text": "Startet das Installationsprogramm, das <b>Mood</b>Frame auch aktuell hält. Es wählt die Version für deinen Prozessor, Intel/AMD oder ARM; auf ARM öffnen sich Videos im Video-Player von Windows.",
        "install.windows.amd64": "Intel/AMD, auch als", "install.windows.arm64": "ARM, auch als",
        "install.linux.text": "Für Debian und Ubuntu; Updates kommen über\u00a0apt.", "install.linux.other": "Andere Distributionen:",
        "install.packaged": "Paketiert mit",
        "install.by": "von Hydraulic ·", "install.updates": "prüft bei jedem Start auf Updates und aktualisiert sich selbst",
        "footer.built": "Entwickelt mit Agentic Coding über", "footer.and": "und",
        "footer.changelog": "Änderungen", "footer.releases": "Releases", "footer.imprint": "Impressum", "footer.privacy": "Datenschutz", "legal.back": "Zurück zu moodframe.art",
        "copy": "Kopieren", "copied": "Kopiert"
    }
}

const MOODS = {
    golden: { image: "mood-vintage-film.jpg",  panel: "panel-vintage-film.png" },
    fog:    { image: "mood-quiet-morning.jpg", panel: "panel-quiet-morning.png" },
    noir:   { image: "mood-sci-fi-cinema.jpg", panel: "panel-sci-fi-cinema.png" },
    bw:     { image: "mood-film-noir.jpg",     panel: "panel-film-noir.png" },
    wild:   { image: "mood-wild-north.jpg",    panel: "panel-wild-north.png" }
}

const state = { lang: "en", mood: "golden", os: detectOS(), release: null }

/*  storage can be blocked (private mode); the page works without it  */
function remember (key, value) {
    try { localStorage.setItem(key, value) }
    catch (e) { /*  not available  */ }
}
function recall (key) {
    try { return localStorage.getItem(key) }
    catch (e) { return null }
}

function t (key) {
    return TEXT[state.lang][key] ?? TEXT.en[key] ?? key
}

/*  the desktop system of the visitor: mac, windows, linux, or null on phones and the unknown  */
function detectOS () {
    const platform = (navigator.userAgentData?.platform ?? navigator.platform ?? "").toLowerCase()
    const agent = navigator.userAgent.toLowerCase()
    if (/android|iphone|ipad|ipod/.test(agent))
        return null
    if (platform.includes("mac") || agent.includes("mac os"))
        return "mac"
    if (platform.includes("win") || agent.includes("windows"))
        return "windows"
    if (platform.includes("linux") || agent.includes("linux") || agent.includes("x11"))
        return "linux"
    return null
}

/*  marks the direct downloads for the processor of a Windows visitor; the installer picks the version itself. Only
    Chromium browsers tell the processor, in the others no line is marked  */
async function markProcessor () {
    try {
        const { architecture } = await navigator.userAgentData.getHighEntropyValues([ "architecture" ])
        const cpu = { arm: "arm64", x86: "amd64" }[architecture]
        if (cpu !== undefined)
            document.querySelector(`[data-cpu="${cpu}"] .hint`).hidden = false
    }
    catch (e) {
        /*  not told  */
    }
}

function applyLanguage () {
    document.documentElement.lang = state.lang
    for (const element of document.querySelectorAll("[data-i18n]"))
        element.textContent = t(element.dataset.i18n)

    /*  texts of our own with markup, here only the name set like the wordmark: <b>Mood</b>Frame  */
    for (const element of document.querySelectorAll("[data-i18n-html]"))
        element.innerHTML = t(element.dataset.i18nHtml)
    for (const button of document.querySelectorAll("[data-lang]"))
        button.setAttribute("aria-pressed", String(button.dataset.lang === state.lang))
    for (const button of document.querySelectorAll("[data-copy]"))
        button.setAttribute("aria-label", t("copy"))
    for (const block of document.querySelectorAll("[data-lang-block]"))
        block.hidden = block.dataset.langBlock !== state.lang
    const label = document.querySelector("[data-os-label]")
    if (label !== null)
        label.textContent = t(`hero.install.${state.os ?? "other"}`)
    applyMood()
    applyRelease()
}

function applyMood () {
    if (document.querySelector("[data-mood-image]") === null)
        return
    const mood = MOODS[state.mood]
    for (const tab of document.querySelectorAll("[data-mood]"))
        tab.setAttribute("aria-selected", String(tab.dataset.mood === state.mood))
    document.querySelector("[data-mood-image]").src = `assets/img/${mood.image}?v=20261116a`
    const panel = document.querySelector("[data-mood-panel]")
    panel.src = `assets/img/${mood.panel}?v=20261116a`
    panel.alt = `${t("mood.panel")} ${t(`mood.${state.mood}.name`)}`
}

function selectOS (os) {
    for (const tab of document.querySelectorAll("[data-os]"))
        tab.setAttribute("aria-selected", String(tab.dataset.os === os))
    for (const panel of document.querySelectorAll("[data-os-panel]"))
        panel.hidden = panel.dataset.osPanel !== os
}

/*  tabs: click, and arrow keys between the tabs of one list  */
function setupTabs (list, onSelect) {
    const tabs = [ ...list.querySelectorAll("[role=tab]") ]
    tabs.forEach((tab, index) => {
        tab.addEventListener("click", () => onSelect(tab))
        tab.addEventListener("keydown", (event) => {
            const step = event.key === "ArrowRight" ? 1 : event.key === "ArrowLeft" ? -1 : 0
            if (step === 0)
                return
            const next = tabs[(index + step + tabs.length) % tabs.length]
            next.focus()
            onSelect(next)
        })
    })
}

/*  the released version, from the metadata Conveyor publishes next to the files (same site, no third party):
    commands, file links and the link to its GitHub release; without it the page names no version  */
async function loadRelease () {
    try {
        const response = await fetch(DOWNLOAD + "metadata.properties", { cache: "no-cache" })
        if (!response.ok)
            return
        const version = (await response.text()).match(/^app\.version=(.+)$/m)?.[1]?.trim()
        if (version === undefined)
            return
        state.release = { version, url: `https://github.com/${REPO}/releases/tag/v${version}` }
        applyRelease()
    }
    catch (e) {
        /*  offline: the page stays without a version number  */
    }
}

function applyRelease () {
    const release = state.release
    if (release === null)
        return
    for (const element of document.querySelectorAll("[data-version]"))
        element.textContent = release.version
    for (const element of document.querySelectorAll("[data-version-tag]")) {
        element.textContent = `v${release.version}`
        element.hidden = false
    }
    for (const element of document.querySelectorAll("[data-version-line]"))
        element.hidden = false
    for (const link of document.querySelectorAll("[data-file]"))
        link.href = DOWNLOAD + link.dataset.file.replace("{v}", release.version)
    for (const link of document.querySelectorAll("[data-release-link]"))
        link.href = release.url
}

function setupCopy () {
    for (const button of document.querySelectorAll("[data-copy]")) {
        button.addEventListener("click", async () => {
            const pre = button.parentElement.querySelector("pre").cloneNode(true)
            pre.querySelectorAll(".prompt").forEach((prompt) => prompt.remove())
            try {
                await navigator.clipboard.writeText(pre.textContent.trim())
                button.classList.add("done")
                button.textContent = "✓"
                button.setAttribute("aria-label", t("copied"))
                setTimeout(() => {
                    button.classList.remove("done")
                    button.textContent = "⧉"
                    button.setAttribute("aria-label", t("copy"))
                }, 1600)
            }
            catch (e) {
                /*  clipboard not allowed: the command stays selectable  */
            }
        })
    }
}

function setupNav () {
    const nav = document.getElementById("nav")
    const toggle = nav.querySelector(".menu-toggle")
    const update = () => nav.classList.toggle("scrolled", window.scrollY > 40)
    window.addEventListener("scroll", update, { passive: true })
    update()
    toggle.addEventListener("click", () => {
        const open = nav.classList.toggle("open")
        toggle.setAttribute("aria-expanded", String(open))
    })
    for (const link of nav.querySelectorAll(".links a"))
        link.addEventListener("click", () => {
            nav.classList.remove("open")
            toggle.setAttribute("aria-expanded", "false")
        })
}

function init () {
    const asked = new URLSearchParams(location.search).get("lang")
    const stored = recall("lang")
    state.lang = TEXT[asked] ? asked : TEXT[stored] ? stored : "en"

    for (const button of document.querySelectorAll("[data-lang]"))
        button.addEventListener("click", () => {
            state.lang = button.dataset.lang
            remember("lang", state.lang)
            applyLanguage()
        })

    /*  the main page only: mood and install tabs; imprint and privacy have just the language switch  */
    const moodTabs = document.querySelector("[data-mood-tabs]")
    if (moodTabs !== null)
        setupTabs(moodTabs, (tab) => {
            state.mood = tab.dataset.mood
            applyMood()
        })
    const osTabs = document.querySelector("[data-os-tabs]")
    if (osTabs !== null) {
        setupTabs(osTabs, (tab) => selectOS(tab.dataset.os))
        if (state.os !== null) {
            selectOS(state.os)
            document.querySelector(`[data-os="${state.os}"] .hint`).hidden = false
        }
        if (state.os === "windows")
            markProcessor()
        document.querySelector("[data-install-button]").addEventListener("click", () => {
            if (state.os !== null)
                selectOS(state.os)
        })
    }

    setupNav()
    setupCopy()
    applyLanguage()
    loadRelease()
}

init()
