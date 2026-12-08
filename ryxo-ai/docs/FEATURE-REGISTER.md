# RYXO AI master feature register

Product: RYXO AI (standalone desktop application). Edition definitions (Lite, Max, Infinity) are unchanged by this
document. Nothing here is published or released.

Statuses are exactly these seven and nothing else:
VERIFIED COMPLETE | IMPLEMENTED NOT FULLY VERIFIED | PARTIALLY IMPLEMENTED | NOT IMPLEMENTED | BLOCKED |
INTENTIONALLY REMOVED | SUPERSEDED

A page, a class, a button or an interface existing does not make a feature complete. "Verified" means there is a test
or a captured run in this repository that would fail if the feature stopped working.

Platform requirement: LINUX-VERIFIED means the test or capture was run on this machine (Linux, no microphone, no
image model). WINDOWS-UNVERIFIED means the code path is written for Windows and has never been run on Windows.

Release priority: P1 (ships), P2 (ships if finished), P3 (later).

## Counts

| Status | Count |
|---|---|
| VERIFIED COMPLETE | 48 |
| IMPLEMENTED NOT FULLY VERIFIED | 2 |
| PARTIALLY IMPLEMENTED | 2 |
| NOT IMPLEMENTED | 10 |
| BLOCKED | 0 |
| INTENTIONALLY REMOVED | 1 |
| SUPERSEDED | 3 |

The 52 built items are the 48 + 2 + 2. The ten NOT IMPLEMENTED items sit outside that 52 and are listed after it.
Earlier summary arithmetic was wrong (it said 46 verified); the per-item labels were right and the total is 52.

## The 52 built items, in build order

| ID | Feature | Status | Priority | Original requirement | Source files | Tests | What is missing | Depends on | How it will be verified | Platform |
|---|---|---|---|---|---|---|---|---|---|---|
| F-001 | Module skeleton and capability registry | VERIFIED COMPLETE | P1 | One registry of what each edition includes | editions/EditionRegistry.java, app/resources/editions.json | registry validation tests | nothing | none | registry validation tests | LINUX-VERIFIED |
| F-002 | Model manager | VERIFIED COMPLETE | P1 | Download, verify, install and remove local models | models/ModelManager.java, models/Downloader.java | download, checksum, resume tests | nothing | none | real download, checksum, pause and resume in the suite | LINUX-VERIFIED |
| F-003 | Inference engine and chat | VERIFIED COMPLETE | P1 | Chat with a local model, streaming, unlimited length | engine/EngineManager.java, engine/LlamaCppEngine.java, chat/ChatService.java | round-trip test, chat tests | nothing | F-002 | one real message, first token measured | LINUX-VERIFIED |
| F-004 | Memory store and recall | VERIFIED COMPLETE | P1 | Store approved facts once and use them across conversations | memory/MemoryStore.java, chat/ContextBuilder.java | memory tests | nothing | none | store, dedupe, recall tests | LINUX-VERIFIED |
| F-005 | Documents import and extraction | VERIFIED COMPLETE | P1 | Import files, extract text, chunk, search inside one | docs/DocumentService.java | document tests | nothing | none | import and extract tests | LINUX-VERIFIED |
| F-006 | Knowledge base with citations | PARTIALLY IMPLEMENTED | P2 | Index approved sources and answer with citations | kb/KnowledgeBase.java | kb tests | answers are grounded through context, but no page proves a citation reaches an answer | F-005, F-003 | a question asked on the knowledge page with the cited source shown | LINUX-VERIFIED |
| F-007 | Tools library | VERIFIED COMPLETE | P1 | Ten tools, each gated, confirmation before destructive work | tools/ToolRegistry.java | tool tests | nothing | F-003 | per-tool tests | LINUX-VERIFIED |
| F-008 | Workflows | VERIFIED COMPLETE | P2 | Reusable local steps with confirmation gates | workflow/WorkflowEngine.java, ui/WorkflowsPage.java | workflow tests | nothing | F-007 | workflow run tests | LINUX-VERIFIED |
| F-009 | Extensions | VERIFIED COMPLETE | P3 | Manifest scanning and permissions | ext/ExtensionManager.java, ui/ExtensionsPage.java | extension tests | nothing | none | scan and permission tests | LINUX-VERIFIED |
| F-010 | Voice stack detection | VERIFIED COMPLETE | P1 | Say which recognition and speech engine is present, and why not | voice/VoiceService.java, voice/RecognitionEngine.java, voice/tts/TtsEngines.java | voice detection tests | nothing | none | detection tests | LINUX-VERIFIED |
| F-011 | Image generation service | IMPLEMENTED NOT FULLY VERIFIED | P2 | Local image generation through a separately licensed model | image/ImageService.java, ui/ImagesPage.java | state tests only | no licensed image model on this machine; no generation has been run | F-002 | a real generation run with a licensed model, output inspected | LINUX-VERIFIED |
| F-012 | Launcher and interface styling | VERIFIED COMPLETE | P1 | A window that opens and behaves | ui/Launcher.java, ui/Main.java, ui/Theme.java | UI captures | nothing | none | captured runs | LINUX-VERIFIED |
| F-013 | Topic policy per edition | VERIFIED COMPLETE | P1 | No content filter added by the application | editions/TopicPolicy.java | topic policy tests | nothing | none | policy tests | LINUX-VERIFIED |
| F-014 | Settings panel, sidebar, drag and drop | VERIFIED COMPLETE | P1 | Configuration surface and a collapsible sidebar | ui/SettingsPanel.java, ui/Main.java | UI captures | nothing | none | captured runs | LINUX-VERIFIED |
| F-015 | Memory page | VERIFIED COMPLETE | P1 | See, add, edit and delete what is remembered | ui/MemoryPage.java | UI capture | nothing | F-004 | captured run | LINUX-VERIFIED |
| F-016 | Bidi layout and conversation names | VERIFIED COMPLETE | P1 | Arabic lays out correctly line by line | ui/Bidi.java, ui/Paragraph.java, chat/ConversationNaming.java | bidi tests, captures | nothing | none | tests and captures | LINUX-VERIFIED |
| F-017 | Size disclosure per component | VERIFIED COMPLETE | P1 | Every size names what it measures | docs/SIZES.md, ui/ModelsPage.java, ui/VoicePage.java | size tests | nothing | none | measured figures in the suite | LINUX-VERIFIED |
| F-018 | Edition table | VERIFIED COMPLETE | P1 | Max shares Infinity's engine, Lite is chat only | app/resources/editions.json | edition tests | nothing | none | registry tests | LINUX-VERIFIED |
| F-019 | Components encrypted at rest | VERIFIED COMPLETE | P1 | Components encrypted on disk, limits written down | crypto/, install/ | encryption tests | nothing | none | round-trip tests | LINUX-VERIFIED |
| F-020 | One install plan | VERIFIED COMPLETE | P1 | Every size comes from one plan | install/InstallPlan.java | install plan tests | nothing | none | plan tests | LINUX-VERIFIED |
| F-021 | Installer | VERIFIED COMPLETE | P1 | Walk the plan, verify, encrypt, safe to re-run | install/Installer.java | installer tests | nothing | F-020 | installer tests | LINUX-VERIFIED |
| F-022 | Setup page | VERIFIED COMPLETE | P1 | Every component with its real size before download | ui/SetupPage.java | UI capture | nothing | F-020 | captured run | LINUX-VERIFIED |
| F-023 | Encrypted weights through one resolver | VERIFIED COMPLETE | P1 | The engine opens encrypted weights | engine/LlamaCppEngine.java, models/ModelManager.java | encrypted engine tests | nothing | F-019 | tests | LINUX-VERIFIED |
| F-024 | First-run wizard | VERIFIED COMPLETE | P1 | Welcome to a working chat | ui/Wizard.java | wizard tests, capture | nothing | F-021 | tests and capture | LINUX-VERIFIED |
| F-025 | Documents, knowledge, workflows, extensions pages | VERIFIED COMPLETE | P1 | A page for each surface | ui/DocumentsPage.java, ui/KnowledgePage.java, ui/WorkflowsPage.java, ui/ExtensionsPage.java | captures | nothing | F-005, F-006, F-008, F-009 | captures | LINUX-VERIFIED |
| F-026 | Images page | VERIFIED COMPLETE | P2 | Show the image model, its licence and its size | ui/ImagesPage.java | capture | nothing | F-011 | capture | LINUX-VERIFIED |
| F-027 | Notification centre | VERIFIED COMPLETE | P2 | Record installs and engine failures with local times | core/Notifications.java, ui/NotificationsPage.java | notification tests | nothing | none | tests | LINUX-VERIFIED |
| F-028 | Edition badge and honest notices | VERIFIED COMPLETE | P1 | No false state in the window | ui/Main.java | captures | nothing | F-018 | captures | LINUX-VERIFIED |
| F-029 | Language catalogue with Arabic | VERIFIED COMPLETE | P1 | Every interface string in both languages | core/I18n.java, app/resources/i18n/en.tsv, app/resources/i18n/ar.tsv | i18n missing-key test | nothing | none | test fails on a missing key | LINUX-VERIFIED |
| F-030 | Every page speaks the language | VERIFIED COMPLETE | P1 | Changing language rebuilds the window in it | ui/Main.java, ui/SettingsPanel.java | i18n tests, captures | nothing | F-029 | tests and captures | LINUX-VERIFIED |
| F-031 | Arabic in the service layer | VERIFIED COMPLETE | P1 | Services speak the interface language too | image/, models/, install/, voice/ | tests | nothing | F-029 | tests | LINUX-VERIFIED |
| F-032 | Arabic typography | VERIFIED COMPLETE | P1 | Font family, line height, authored paragraph breaks | ui/Theme.java, ui/Paragraph.java | captures | nothing | none | captures | LINUX-VERIFIED |
| F-033 | RTL corrections | VERIFIED COMPLETE | P1 | Fields, labels, cards and empty states follow page direction | ui/*.java | captures | nothing | F-016 | captures | LINUX-VERIFIED |
| F-034 | Sidebar scroll | VERIFIED COMPLETE | P2 | Composer and status bar stay on screen | ui/Main.java | capture | nothing | none | capture | LINUX-VERIFIED |
| F-035 | Small-engine quality | VERIFIED COMPLETE | P1 | The small engine answers instead of babbling | chat/Persona.java, chat/ChatService.java | chat tests | nothing | F-003 | tests | LINUX-VERIFIED |
| F-036 | Short state sentences | VERIFIED COMPLETE | P2 | Status bar in a few words | ui/Main.java | capture | nothing | none | capture | LINUX-VERIFIED |
| F-037 | Reproducible Lite package | VERIFIED COMPLETE | P1 | App, jars and its own runtime in one archive | packaging/build-lite.sh | measured build | nothing | none | 41,519,627 packed / 105,130,769 unpacked, measured | LINUX-VERIFIED |
| F-038 | Sizes documentation | VERIFIED COMPLETE | P1 | Every figure says what it measures | docs/SIZES.md | re-measured | nothing | none | measured | LINUX-VERIFIED |
| F-039 | Spoken-text layer | PARTIALLY IMPLEMENTED | P2 | The voice is given the sentence as it is said | voice/SpokenText.java, voice/SpokenRewriter.java, app/resources/voice/spoken-ar.tsv | spoken text tests | the shipped spoken-form table is empty and the rewrite is off on Lite | F-010, F-003 | a spoken sentence produced from a shipped form and heard | LINUX-VERIFIED |
| F-040 | Assistant name from the voice | VERIFIED COMPLETE | P1 | One place decides the assistant's name | chat/Persona.java, voice/VoiceProfile.java | persona tests | nothing | none | tests | LINUX-VERIFIED |
| F-041 | Spoken chat answers | IMPLEMENTED NOT FULLY VERIFIED | P1 | Answers spoken sentence by sentence while they stream, stoppable | voice/SpeechQueue.java, ui/Main.java | speech queue tests | no voice model on this machine, so nothing has been heard | F-010, F-039 | audio produced and measured | LINUX-VERIFIED |
| F-042 | Desktop link file removed; engine strings in the catalogue | VERIFIED COMPLETE | P1 | No back door to Desktop; every state in the user's language | ui/App.java, engine/EngineManager.java | engine string tests | nothing | none | tests | LINUX-VERIFIED |
| F-043 | Vad | VERIFIED COMPLETE | P1 | Where speech starts and stops | voice/Vad.java | vad tests | nothing | none | tests | LINUX-VERIFIED |
| F-044 | WakeWord | VERIFIED COMPLETE | P1 | Which phrase woke it and the command after it | voice/WakeWord.java | wake word tests including the tie regression | nothing | none | tests | LINUX-VERIFIED |
| F-045 | ArabicTextNormalizer | VERIFIED COMPLETE | P1 | Numbers, times and percentages reach the engine as words | voice/tts/ArabicTextNormalizer.java | normaliser tests | nothing | none | tests | LINUX-VERIFIED |
| F-046 | Personas and wake words as data | VERIFIED COMPLETE | P1 | Wake words are data, a phrase selects its voice | chat/Personas.java | persona tests | nothing | F-040 | tests | LINUX-VERIFIED |
| F-047 | Commands | VERIFIED COMPLETE | P1 | A fixed vocabulary over what the window can do | tools/Commands.java, tools/CommandRunner.java | command tests including the whole-word regression | nothing | none | tests and captured run | LINUX-VERIFIED |
| F-048 | ProductIdentity | VERIFIED COMPLETE | P1 | One answer to what build this is | core/ProductIdentity.java | identity tests | the signed record does not exist yet; the fallback is stated as a fallback | none | tests | LINUX-VERIFIED |
| F-049 | AiStatus | VERIFIED COMPLETE | P1 | Every engine state as a sentence with the next step | core/AiStatus.java | ai status tests | nothing | F-003 | tests and captured run | LINUX-VERIFIED |
| F-050 | Matching regression tests | VERIFIED COMPLETE | P1 | The two defects carried from Desktop cannot return | voice/WakeWord.java, tools/Commands.java | two named regression tests | nothing | none | tests | LINUX-VERIFIED |
| F-051 | Coding workspace | VERIFIED COMPLETE | P2 | Editor, language, six actions, answer pane, copy, export, never runs code | ui/CodingPage.java | captured run with a real answer | highlighting, comparison and project analysis are separate items (N-010) | F-003 | captured answer in the pane | LINUX-VERIFIED |
| F-052 | Coding page corrections | VERIFIED COMPLETE | P2 | It starts the model itself, its status is visible, its stop button says stop | ui/CodingPage.java | captures | nothing | F-051 | captures | LINUX-VERIFIED |

## Removed and superseded

| ID | Feature | Status | Priority | Original requirement | Source files | Tests | What happened | Depends on | How it will be verified | Platform |
|---|---|---|---|---|---|---|---|---|---|---|
| R-001 | Desktop link file (ryxo-ai.json) | INTENTIONALLY REMOVED | P1 | A revocable link for Desktop to borrow this engine | (removed) bridge/AiLinkFile.java | the test that proved it was removed with it | deleted on purpose: a file any Desktop build could read, not managed, not revocable | none | absence of the class in the tree | LINUX-VERIFIED |
| S-001 | No edition chosen yet | SUPERSEDED | P1 | Tell the user no edition was chosen | ui/Main.java, i18n | identity tests | replaced by ProductIdentity | F-048 | tests | LINUX-VERIFIED |
| S-002 | Personas stored name | SUPERSEDED | P1 | Persona carried the assistant's name | chat/Personas.java | persona tests | the voice decides the name; a second copy is a second truth | F-040 | tests | LINUX-VERIFIED |
| S-003 | Desktop bridge capability | SUPERSEDED | P3 | Optional revocable connection to RYXO Desktop | app/resources/editions.json | none | lives in the Integration Manager (Phase 2, Desktop agent); the capability sentence must say so and mark it as arriving | Phase 2 | not built here by design | LINUX-VERIFIED |

## Declared and not built (outside the 52)

| ID | Feature | Status | Priority | Original requirement | Source files | Tests | What is missing | Depends on | How it will be verified | Platform |
|---|---|---|---|---|---|---|---|---|---|---|
| N-001 | Conversation organisation | NOT IMPLEMENTED | P2 | Rename, pin, archive, folders, delete with confirmation, local persistence | ui/Main.java, chat/Conversation.java | none | no interface uses the pinned, archived or folder fields; no rename; no export | F-003 | UI test plus persistence across restart | LINUX-VERIFIED |
| N-002 | Dashboard customisation | NOT IMPLEMENTED | P3 | Reorder, hide and restore dashboard widgets, existing visual system preserved | (none) | none | no dashboard exists | a dashboard | UI test | LINUX-VERIFIED |
| N-003 | Advanced documents | NOT IMPLEMENTED | P2 | Section navigation, comparison, section-aware questions, source references, large files | docs/, ui/DocumentsPage.java | none | no comparison, no section navigation, no questioning from the page | F-005 | page question answered and grounded | LINUX-VERIFIED |
| N-004 | Structured notes | NOT IMPLEMENTED | P3 | Titles, sections, tags, search, edit, save, export, linking | (none) | none | no code at all | F-003 | CRUD and export test | LINUX-VERIFIED |
| N-005 | Image understanding | NOT IMPLEMENTED | P2 | Image questions through supported local models | chat/, models/ModelSpec.java | none | no image is ever sent to a model; the vision flag is read nowhere | a vision-capable model | real inference on an image | LINUX-VERIFIED |
| N-006 | Audio tools | NOT IMPLEMENTED | P3 | Real local audio file processing, no invented generation | voice/ | none | no file transcription path | F-010 | transcribe a file and show the text | LINUX-VERIFIED |
| N-007 | Personalisation | NOT IMPLEMENTED | P2 | Response style, language, saved instructions, local context, model and voice preferences, inspectable and disableable | (none) | none | nothing beyond settings | F-004 | controls that change behaviour and can be turned off | LINUX-VERIFIED |
| N-008 | Advanced customisation | NOT IMPLEMENTED | P3 | Backgrounds, animation intensity, density, full interface control, no fake controls | ui/Theme.java | none | dark/light, four accents, font size only | F-012 | each control has a visible effect | LINUX-VERIFIED |
| N-009 | Extension development | NOT IMPLEMENTED | P3 | Manifest, permissions, validation, install, enable, disable, remove, compatibility, safe mode, developer documentation | ext/ | none | manager exists, developer surface does not | F-009 | install a sample extension end to end | LINUX-VERIFIED |
| N-010 | Code highlighting, comparison and project analysis | NOT IMPLEMENTED | P2 | Four languages highlighted with line numbers; computed diff; authorised folder analysis | ui/CodingPage.java | none | none of the three exists yet | F-051 | captures and diff unit tests | LINUX-VERIFIED |

## Arithmetic

52 built items = 48 VERIFIED COMPLETE + 2 IMPLEMENTED NOT FULLY VERIFIED (F-011, F-041) + 2 PARTIALLY IMPLEMENTED
(F-006, F-039). Ten NOT IMPLEMENTED items (N-001 to N-010) sit outside the 52. One INTENTIONALLY REMOVED (R-001) and
three SUPERSEDED (S-001 to S-003) are recorded so their absence is explained rather than surprising.

## Verification rules used here

- A feature is VERIFIED COMPLETE only when a test in the suite or a captured run in this repository would fail if it
  stopped working.
- A feature that needs hardware or a model this machine does not have is IMPLEMENTED NOT FULLY VERIFIED, never
  VERIFIED COMPLETE.
- A capability declared in editions.json with no implementation is NOT IMPLEMENTED, and it stays in this register
  until either the code exists or the sentence is corrected with the owner's approval.
