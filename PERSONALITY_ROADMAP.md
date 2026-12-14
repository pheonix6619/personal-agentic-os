# Personality System Roadmap & Sprint Tracker

Tracked for the upcoming **Personalities Update (`v1.3.7`)**:

1. **Per-Personality Unique Accent Colors**
   - Assign a distinct signature color hex to every built-in and custom `AssistantPersonality`:
     - `Friendly` -> Emerald `#34D399`
     - `Professional` -> Cobalt `#3B82F6`
     - `Concise` -> Cyan `#06B6D4`
     - `Teacher` -> Amber `#F59E0B`
     - `Technical` -> Indigo `#6366F1`
     - `Creative` -> Coral Rose `#F43F5E`
     - `Critical` -> Violet `#A855F7`
     - `Custom` -> Teal `#14B8A6` (user-selectable swatch on custom personas)
   - Switching the active personality automatically switches the app's active accent color (`AtelierTheme` / `PreferencesStore`) to match that personality.

2. **Coordinated Harmonic Palette Roles (Applied Across Thinking, UI Chrome & Themes — Keeping Chat Response White Only)**
   - Never apply one flat color everywhere, and **keep assistant chat response text & Markdown headings strictly neutral white (`onBackground`)** so reading stays untouched:
     - `signal`: primary accent dot, focus border, `>-` eye mark (`>`), and Chat mode pill
     - `thinkingTone`: harmonized secondary shade for *"Thinking / Thought process"* telemetry & spinner (distinct from `signal`)
     - `uiHeadingTint`: subtle readable tint for UI screen headers, Settings group titles, and active labels (never chat responses)
     - `surfaceTint`: soft tinted highlight for active UI pills and cards

3. **Reminder for Next Sprint**
   - Proactively remind the user when starting the next sprint that Personalities + Persona-to-Accent synchronization is queued next.
