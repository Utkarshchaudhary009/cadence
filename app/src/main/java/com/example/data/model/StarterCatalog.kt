package com.example.data.model

data class CatalogEntry(
    val catalogId: String,
    val title: String,
    val author: String,
    val sourceType: SourceType,
    val category: String,
    val accentKey: String,
    val coverKey: String,
    val estimatedMinutes: Int,
    val rating: Double,
    val summary: String,
    val chapters: List<AudioChapter>,
    val isDefaultLibraryItem: Boolean = false
)

object StarterCatalog {
    val entries: List<CatalogEntry> = listOf(
        CatalogEntry(
            catalogId = "cat_midnight_atlas",
            title = "Letters from the Midnight Atlas",
            author = "Clara Vance",
            sourceType = SourceType.BOOK,
            category = "Literary Fiction",
            accentKey = "BLUSH",
            coverKey = "midnight_atlas",
            estimatedMinutes = 18,
            rating = 4.8,
            summary = "An intimate collection of late-night dispatches from mapmakers, lighthouse keepers, and restless travelers.",
            isDefaultLibraryItem = true,
            chapters = listOf(
                AudioChapter(
                    title = "Chapter One · The Quiet Cartographer",
                    body = "They were the last people you would ever expect to be involved in anything strange or mysterious, because they simply did not hold with such nonsense. Every evening at half past seven, Julian folded his brass compass inside a strip of linen and walked down to the harbor steps. The sea smelled of cold iron and rain. He carried a leather notebook filled not with coastlines, but with the small sounds that cities make right before midnight. A tram braking two avenues away, a baker sliding trays into brick ovens, and the unmistakable hush when snow begins to settle over rooftops. When people ask how he learned to listen so closely, he always smiles and points at the black cat curled beside his lamp."
                ),
                AudioChapter(
                    title = "Chapter Two · Ink on Parchment",
                    body = "Before the first ferry crossed the bay, the station master hung three amber lanterns along the timber pier. Letters arrived in canvas sacks tied with hemp twine, each one carrying a distinct rhythm of its sender's handwriting. Julian discovered that reading a letter aloud changed its meaning completely. Written sentences looked polite and restrained on paper, yet spoken aloud they revealed hesitation, warmth, and sudden bursts of laughter. That winter he began recording margins with tiny musical markings so he would remember where to pause and where to let a phrase linger in the cold air."
                ),
                AudioChapter(
                    title = "Chapter Three · Letters From No One",
                    body = "On the third Tuesday of November, an envelope without a stamp or return address slipped beneath the studio door. Inside lay a single sheet of heavy cotton paper folded cleanly into thirds. It spoke of a glass conservatory high above the river where rare winter orchids bloomed beneath flickering gas lamps. Whoever wrote the page understood that attention is the rarest currency in a hurried century. As Julian read each paragraph aloud, the wind tapped softly against the skylight, as though the city itself were leaning closer to hear how the story ended."
                )
            )
        ),
        CatalogEntry(
            catalogId = "cat_quiet_craft",
            title = "The Architecture of Calm Attention",
            author = "Dr. Maya Linwood",
            sourceType = SourceType.BOOK,
            category = "Mindfulness",
            accentKey = "SAGE",
            coverKey = "quiet_craft",
            estimatedMinutes = 14,
            rating = 4.9,
            summary = "How shifting from frantic screen-skimming to deep auditory focus restores creativity and lowers cognitive fatigue.",
            isDefaultLibraryItem = true,
            chapters = listOf(
                AudioChapter(
                    title = "Chapter One · Why Ears Outlast Eyes",
                    body = "Modern knowledge workers spend more than nine hours a day scanning glowing rectangles packed with alerts, tabs, and competing headlines. By late afternoon, visual fatigue makes even a favorite novel feel like another chore on a checklist. Yet human beings evolved for hundreds of thousands of years as oral storytellers and attentive listeners. When you trade scrolling for listening on a brisk morning walk, your visual cortex rests while your imagination steps forward to paint every scene in vivid color. Suddenly a thirty-minute commute becomes a quiet sanctuary for curiosity."
                ),
                AudioChapter(
                    title = "Chapter Two · Designing a Listening Ritual",
                    body = "Habits rarely stick through willpower alone; they thrive when attached to sensory cues we already enjoy. Start by pairing ten minutes of audio reading with your morning coffee, evening dishwashing, or sunset walk around the block. Experiment with playback speed until the voice matches your natural pace of thought. Most listeners discover that one point two five times speed feels crisp and conversational for essays, while natural one times speed gives fiction and poetry room to breathe. Bookmark a single resonant sentence each day so insights stay anchored long after the chapter finishes."
                )
            )
        ),
        CatalogEntry(
            catalogId = "cat_amber_essays",
            title = "Sunlit Paths & Slow Ideas",
            author = "Henrik Solberg",
            sourceType = SourceType.ARTICLE,
            category = "Design & Culture",
            accentKey = "SAND",
            coverKey = "amber_essays",
            estimatedMinutes = 9,
            rating = 4.6,
            summary = "Field notes from desert studios, Scandinavian printshops, and the quiet discipline of building things meant to last.",
            isDefaultLibraryItem = true,
            chapters = listOf(
                AudioChapter(
                    title = "Part One · The Discipline of Restraint",
                    body = "Walk into any timeless workshop and the first thing you notice is what is missing. There are no flashing dashboards, no overflowing drawers of half-used gadgets, and no clutter competing for your gaze. Every tool rests within arm's reach because it earned its place through decades of daily use. Good writing and great software follow the exact same principle. Clarity is never an accident; it is the patient removal of everything that obscures the core idea."
                ),
                AudioChapter(
                    title = "Part Two · Walking at Three Miles an Hour",
                    body = "Ideas rarely arrive when we stare furiously at a blank page. They tend to surface halfway up a sunlit ridge or while pacing quietly along a familiar neighborhood lane. At three miles an hour, your peripheral vision opens wide and your subconscious begins stitching together half-remembered essays, conversations, and observations from weeks ago. Listening to thoughtful prose while moving turns ordinary miles into a dialogue with the best minds in history."
                )
            )
        ),
        CatalogEntry(
            catalogId = "cat_blue_horizon",
            title = "Signals Across the Night Sky",
            author = "Prof. Aris Thorne",
            sourceType = SourceType.BOOK,
            category = "Science",
            accentKey = "INDIGO",
            coverKey = "blue_horizon",
            estimatedMinutes = 22,
            rating = 4.7,
            summary = "From brass observatory lenses to deep-space radio arrays, the extraordinary story of how humanity learned to listen to the cosmos.",
            isDefaultLibraryItem = false,
            chapters = listOf(
                AudioChapter(
                    title = "Chapter One · Listening to Starlight",
                    body = "For centuries, astronomy was purely an art of seeing. Observers climbed wooden ladders inside unheated domes, squinting through brass eyepieces to sketch lunar craters and the pale rings of Saturn by hand. Everything changed in the twentieth century when engineers realized the sky was not silent at all. Beneath visible starlight hummed a vast symphony of radio waves, cosmic microwaves, and rhythmic pulsar beats echoing across billions of light years."
                ),
                AudioChapter(
                    title = "Chapter Two · The Golden Record",
                    body = "In nineteen seventy-seven, a small team of scientists, musicians, and poets assembled a copper phonograph disk plated in gold and bolted it to the side of the Voyager spacecraft. Alongside whale songs, Bach preludes, and thunderclouds, they recorded spoken greetings in fifty-five human languages. Even across interstellar emptiness, humanity chose the warmth of the spoken voice as its most enduring signature."
                )
            )
        ),
        CatalogEntry(
            catalogId = "cat_morning_brief",
            title = "The Art of Learning Out Loud",
            author = "Elena Rostova",
            sourceType = SourceType.ARTICLE,
            category = "Productivity",
            accentKey = "MIST",
            coverKey = "quiet_craft",
            estimatedMinutes = 7,
            rating = 4.5,
            summary = "A concise playbook for converting unread browser tabs, research PDFs, and newsletters into an effortless daily audio queue.",
            isDefaultLibraryItem = false,
            chapters = listOf(
                AudioChapter(
                    title = "Section One · Clearing the Read-It-Later Graveyard",
                    body = "Almost everyone keeps a sprawling graveyard of saved links, long-form newsletters, and downloaded PDFs promising to read them over the weekend. Yet weekends arrive and the pile only grows taller. The breakthrough happens when you stop treating articles as visual homework and start treating them like a curated podcast playlist. Drop a link or document into your audio queue, slip on your headphones, and watch months of backlog dissolve in a single week."
                )
            )
        ),
        CatalogEntry(
            catalogId = "cat_stories_mothers",
            title = "Short Stories for Rainy Trains",
            author = "Chris Mercer",
            sourceType = SourceType.BOOK,
            category = "Short Stories",
            accentKey = "BLUSH",
            coverKey = "midnight_atlas",
            estimatedMinutes = 12,
            rating = 4.4,
            summary = "Crisp, atmospheric short fiction crafted specifically to last the length of a single train ride across town.",
            isDefaultLibraryItem = false,
            chapters = listOf(
                AudioChapter(
                    title = "Story One · Platform Four",
                    body = "Rain drummed steadily against the iron canopy of Platform Four while commuters huddled around the warmth of the espresso kiosk. Nora kept her coat collar turned high and watched the departure board flicker from amber to green. Inside her satchel sat a dog-eared paperback whose pages had survived three apartments and two oceans. When the local express finally rolled in, she found a corner seat by the fogged glass, pressed play, and let the narrator carry her out of the storm."
                )
            )
        )
    )
}
