<script setup>
import { computed, onMounted, ref } from 'vue'

// Every column measures in its own unit, which is why each carries a note naming it.
// Compared across columns the numbers mean nothing.
const COLUMNS = [
  {
    key: 'bm25',
    title: 'BM25',
    note: 'Postgres FTS, BM25 1 bis 12',
    scale: 'BM25 gewichtet seltene Wörter höher und rechnet die Absatzlänge heraus. Um 2 '
      + 'herum greift ein einzelnes häufiges Wort, ab etwa 8 treffen mehrere seltene.'
  },
  {
    key: 'dense',
    title: 'Semantisch',
    // Highlighting uses the same tsquery as the left column although no word was compared
    // for this ranking. Without the second sentence a marked word reads like the reason
    // for the hit.
    note: 'multilingual-e5-base, Kosinus 0.80 bis 0.94. Hervorhebung ist Lesehilfe, '
      + 'für die Rangfolge ohne Bedeutung',
    scale: 'Kosinusähnlichkeit. Der Korpusdurchschnitt liegt bei 0.843, ein Absatz gegen '
      + 'sich selbst bei 0.938. Erst ab etwa 0.87 hebt sich ein Treffer wirklich ab.'
  },
  {
    key: 'hybrid',
    title: 'Hybrid',
    note: 'RRF über beide Ranglisten, 0.05 bis 0.11',
    scale: 'Summe von 1/(5 + Rang) aus beiden Ranglisten, die BM25-Seite zu einem '
      + 'Fünftel gewichtet. Nicht vergleichbar mit den anderen Spalten. In beiden '
      + 'Listen vorzukommen hebt einen Absatz, Hybrid sortiert also auch nach '
      + 'Übereinstimmung und nicht nur nach Rang.'
  }
]

// The examples are goldset questions, by id, so that clicking one also brings up the
// expected answers. Fixed ids rather than a random pick, because a demo has to be
// repeatable. Chosen to span the range instead of showing the same thing three times:
// per set one clear win for each column and one case that is instructive precisely
// because it goes badly. Re-check against eval/results.md when retrieval changes.
const EXAMPLE_IDS = ['q01', 'q12', 'q16', 'f08', 'f09', 'f12']

const SET_HINTS = { laien: 'Laiensprache', fachbegriffe: 'Fachbegriff' }

// Cosine similarity in this corpus spans a narrow band well above zero, so an absolute
// threshold is what separates "nothing here answers the question" from a weak but real
// hit. Calibrated between the strongest unanswerable question and the weakest answerable
// one; recalibrate when the embedding model changes.
const NOTHING_CARRIES_BELOW = 0.82

const query = ref('')
const result = ref(null)
const stats = ref(null)
const goldset = ref([])
const loading = ref(false)
const error = ref(null)

onMounted(async () => {
  try {
    stats.value = await (await fetch('/api/stats')).json()
  } catch (event) {
    // Stats are decoration, a failure here must not block the search.
  }
  try {
    goldset.value = await (await fetch('/api/goldset')).json()
  } catch (event) {
    // Without the goldset there are no examples and no marking, but search still works.
  }
})

async function search(text) {
  const q = (text ?? query.value).trim()
  if (!q) return
  query.value = q
  loading.value = true
  error.value = null
  try {
    const response = await fetch(`/api/search?q=${encodeURIComponent(q)}&mode=all`)
    if (!response.ok) throw new Error(`HTTP ${response.status}`)
    result.value = await response.json()
  } catch (event) {
    error.value = String(event.message ?? event)
    result.value = null
  } finally {
    loading.value = false
  }
}

/** Labels per column, used to mark hits that only one column found. */
const labelsByMode = computed(() => {
  const modes = result.value?.modes ?? {}
  return {
    bm25: new Set((modes.bm25?.hits ?? []).map((h) => h.label)),
    dense: new Set((modes.dense?.hits ?? []).map((h) => h.label))
  }
})

function exclusive(modeKey, hit) {
  if (modeKey === 'bm25') return !labelsByMode.value.dense.has(hit.label)
  if (modeKey === 'dense') return !labelsByMode.value.bm25.has(hit.label)
  return false
}

function citation(hit) {
  const article = hit.articleNo ? `Art. ${hit.articleNo}` : hit.label
  return hit.paragraphNo ? `${article} Abs. ${hit.paragraphNo}` : article
}

/**
 * Citation from a bare label, for expected answers that no column returned and that
 * therefore have no card to read the SR number off. It is kept in front because DSG and
 * DSV both have an Art. 20, and these paragraphs appear side by side in that line.
 */
function citeLabel(label) {
  const [sr, article, paragraph] = label.split('/')
  if (!article?.startsWith('art_')) return label
  const number = article.slice(4).replace(/_/g, '')
  return paragraph ? `${sr} Art. ${number} Abs. ${paragraph.slice(4)}` : `${sr} Art. ${number}`
}

const examples = computed(() =>
  EXAMPLE_IDS.map((id) => goldset.value.find((entry) => entry.id === id))
    .filter(Boolean)
    .map((entry) => ({ label: entry.query, hint: SET_HINTS[entry.set] ?? entry.set }))
)

const normalise = (text) => text.trim().toLowerCase().replace(/\s+/g, ' ')

/**
 * The expected answers for the question currently shown, as label to grade, or empty if
 * it is not a goldset question. Matched on the query that produced the result rather
 * than on the input field, so the marking cannot drift from the hits while typing.
 */
const expected = computed(() => {
  const asked = result.value?.query
  if (!asked) return {}
  const entry = goldset.value.find((item) => normalise(item.query) === normalise(asked))
  return Object.fromEntries((entry?.relevant ?? []).map((item) => [item.label, item.grade]))
})

/** Relevant paragraphs this column did not return at all. The interesting part. */
function missing(modeKey) {
  const found = new Set((result.value?.modes?.[modeKey]?.hits ?? []).map((hit) => hit.label))
  return Object.keys(expected.value).filter((label) => !found.has(label))
}

// Where each column's bar starts and ends, calibrated over the goldset questions. BM25 is
// unbounded upwards, the semantic scores sit in a narrow band, and the hybrid range is
// derived from rrf-k: change that parameter or the keyword weight in application.yml and
// this scale has to move with it.
const SCALES = {
  bm25: [1, 12],
  dense: [0.82, 0.9],
  hybrid: [0.05, 0.11]
}

/**
 * Colour instead of a footnote: full primary means the value sits at the top of what this
 * column can reach. Downwards it loses saturation towards grey rather than shifting hue,
 * so a weak hit stays unobtrusive instead of raising an alarm.
 * <p>
 * Hue 243 is the primary from style.css. Its lightness range is deliberately not the one
 * a green scale would use, because indigo reads much darker at the same lightness and the
 * top of the scale would otherwise turn into an unreadable near black.
 */
function scoreColor(modeKey, score) {
  const [low, high] = SCALES[modeKey] ?? [0, 1]
  const t = Math.min(1, Math.max(0, (score - low) / (high - low)))
  return {
    background: `hsl(243, ${Math.round(t * 50)}%, ${96 - Math.round(t * 6)}%)`,
    borderColor: `hsl(243, ${Math.round(t * 40)}%, ${90 - Math.round(t * 10)}%)`,
    color: `hsl(243, ${Math.round(t * 70)}%, ${44 - Math.round(t * 10)}%)`
  }
}

/**
 * If nothing in the semantic column rises above the corpus average, the answer is
 * probably not in the corpus at all. Without this hint five arbitrary paragraphs look
 * exactly like five good hits.
 */
const nothingCarries = computed(() => {
  const hits = result.value?.modes?.dense?.hits ?? []
  return hits.length > 0 && hits.every((hit) => hit.score < NOTHING_CARRIES_BELOW)
})
</script>

<template>
  <div class="page">
    <div class="intro">
      <header>
        <h1>LexSearch</h1>
        <p class="sub">
          Dieselbe Anfrage, drei Ranglisten. Links reine Wortsuche, in der Mitte reine Bedeutung,
          rechts die Fusion aus beiden.
          <span v-if="stats"> Korpus: {{ stats.chunks }} Chunks aus SR {{ stats.laws.join(', ') }}.</span>
        </p>
      </header>
    </div>

    <!-- Without these lines someone has to explain the badges during a talk. Kept to a
         single row so it costs almost no vertical space above the search field. -->
    <ul class="legend">
      <li>
        <span class="badge answer">Antwort</span>
        <span class="badge">Kontext</span>
        laut Goldset
      </li>
      <li><span class="badge exclusive">nur hier</span> nur diese Spalte</li>
      <li><span class="badge">B&nbsp;#7</span> Rang in BM25</li>
      <li><span class="badge">S&nbsp;#3</span> Rang semantisch</li>
      <li>
        <span class="score" :style="scoreColor('dense', 0.9)">0.874</span>
        Score in der Skala dieser Spalte
      </li>
    </ul>

    <form class="search" @submit.prevent="search()">
      <input v-model="query" type="search" placeholder="Frage in Alltagssprache stellen" autofocus />
      <button type="submit" :disabled="loading">{{ loading ? 'sucht ...' : 'Suchen' }}</button>
    </form>

    <div class="examples">
      <button v-for="example in examples" :key="example.label" class="chip" @click="search(example.label)">
        {{ example.label }}<span class="chip-hint">{{ example.hint }}</span>
      </button>
    </div>

    <p v-if="error" class="error">Suche fehlgeschlagen: {{ error }}</p>

    <!-- Without this line the marking reads as if the search had known the answer. -->
    <p v-if="result && Object.keys(expected).length" class="expected-note">
      Diese Frage steht im Goldset. Markiert ist die Musterlösung, also die Absätze, die
      von Hand als richtig gelabeled wurden.
    </p>

    <p v-if="nothingCarries" class="nothing">
      Kein Absatz hebt sich vom Korpusdurchschnitt ab. Die Frage hat im DSG und in der DSV
      vermutlich keine Antwort.
    </p>

    <div v-if="result" class="columns">
      <section v-for="column in COLUMNS" :key="column.key" class="column">
        <div class="column-head">
          <h2>{{ column.title }}</h2>
          <p class="note">{{ column.note }}</p>
          <p class="timing">
            {{ result.modes[column.key]?.hits.length ?? 0 }} Treffer
            <span class="dot">&middot;</span>
            {{ result.modes[column.key]?.tookMs ?? 0 }} ms
          </p>
        </div>

        <p v-if="!result.modes[column.key]?.hits.length" class="empty">Keine Treffer.</p>

        <article
          v-for="hit in result.modes[column.key]?.hits ?? []"
          :key="hit.label"
          class="hit"
          :class="{ 'is-answer': expected[hit.label] === 2, 'is-context': expected[hit.label] === 1 }"
        >
          <div class="hit-head">
            <span class="rank">{{ hit.rank }}</span>
            <!-- The full paragraph hangs off the citation so a hit can be checked
                 without leaving the comparison view. -->
            <span class="cite">
              <a v-if="hit.eliUrl" :href="hit.eliUrl" target="_blank" rel="noopener">{{ citation(hit) }}</a>
              <span v-else>{{ citation(hit) }}</span>
              <span v-if="hit.text" class="preview">{{ hit.text }}</span>
            </span>
            <span v-if="expected[hit.label]" class="badge answer">
              {{ expected[hit.label] === 2 ? 'Antwort' : 'Kontext' }}
            </span>
            <span v-if="exclusive(column.key, hit)" class="badge exclusive">nur hier</span>
            <span v-if="hit.fromKeywordRank" class="badge">B&nbsp;#{{ hit.fromKeywordRank }}</span>
            <span v-if="hit.fromDenseRank" class="badge">S&nbsp;#{{ hit.fromDenseRank }}</span>
            <span class="score" :style="scoreColor(column.key, hit.score)" :title="column.scale">
              {{ hit.score.toFixed(3) }}
            </span>
          </div>
          <p class="heading">{{ hit.heading }}</p>
          <p class="snippet" v-html="hit.snippet"></p>
          <p class="label">{{ hit.label }}</p>
        </article>

        <!-- What a column misses explains its score better than what it found. -->
        <p v-if="missing(column.key).length" class="missed">
          <span class="missed-title">nicht gefunden</span>
          <span v-for="label in missing(column.key)" :key="label" class="missed-item">
            {{ citeLabel(label) }}<span v-if="expected[label] === 1" class="missed-grade">Kontext</span>
          </span>
        </p>
      </section>
    </div>
  </div>
</template>

<style scoped>
.page {
  max-width: 1400px;
  margin: 0 auto;
  padding: 32px 24px 64px;
}

h1 {
  margin: 0;
  font-size: 26px;
  letter-spacing: -0.01em;
}

.sub {
  margin: 6px 0 0;
  color: var(--muted);
  max-width: 70ch;
}

.search {
  display: flex;
  gap: 8px;
}

.search input {
  flex: 1;
  padding: 11px 14px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--panel);
  font-size: 15px;
}

.search input:focus {
  outline: 2px solid var(--accent);
  outline-offset: -1px;
}

.search button {
  padding: 11px 20px;
  border: 0;
  border-radius: 8px;
  background: var(--accent);
  color: #fff;
  font-size: 15px;
  cursor: pointer;
}

.search button:disabled {
  opacity: 0.6;
  cursor: default;
}

.examples {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin: 12px 0 28px;
}

.chip {
  display: inline-flex;
  align-items: baseline;
  gap: 8px;
  padding: 6px 12px;
  border: 1px solid var(--line);
  border-radius: 999px;
  background: var(--panel);
  color: var(--ink);
  font-size: 13px;
  cursor: pointer;
}

.chip:hover {
  border-color: var(--accent);
}

.chip-hint {
  color: var(--muted);
  font-size: 11px;
  text-transform: uppercase;
  letter-spacing: 0.04em;
}

.columns {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 1000px) {
  .columns {
    grid-template-columns: 1fr;
  }
}

.column-head {
  padding-bottom: 10px;
  border-bottom: 2px solid var(--ink);
  margin-bottom: 12px;
}

.column-head h2 {
  margin: 0;
  font-size: 16px;
}

.note,
.timing {
  margin: 2px 0 0;
  color: var(--muted);
  font-size: 12px;
}

.dot {
  padding: 0 4px;
}

.hit {
  background: var(--panel);
  border: 1px solid var(--line);
  border-radius: 8px;
  padding: 12px 14px;
  margin-bottom: 10px;
}

.hit-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-weight: 600;
  font-size: 14px;
}

.rank {
  min-width: 22px;
  height: 22px;
  display: inline-grid;
  place-items: center;
  border-radius: 5px;
  background: var(--subtle);
  color: var(--muted-strong);
  font-size: 12px;
}

.badge {
  padding: 1px 7px;
  border-radius: 999px;
  border: 1px solid var(--line);
  color: var(--muted);
  font-size: 11px;
  font-weight: 500;
}

.badge.exclusive {
  border-color: var(--accent);
  color: var(--accent);
}

.badge.answer {
  border-color: var(--verdict);
  background: var(--verdict);
  color: #fff;
}

/* The goldset verdict. A left edge rather than a full outline, so a marked card still
   sits calmly in the column and the eye can scan for the stripe. */
.hit.is-answer,
.hit.is-context {
  border-color: var(--verdict);
  background: var(--verdict-bg);
  border-left-width: 4px;
}

/* grade 1 is context, not the answer, so it stays visibly weaker. */
.hit.is-context {
  border-left-style: dashed;
  background: var(--panel);
}

.expected-note {
  margin: 0 0 14px;
  padding: 9px 12px;
  border-left: 4px solid var(--verdict);
  background: var(--verdict-bg);
  border-radius: 0 6px 6px 0;
  font-size: 13px;
  color: var(--ink);
}

.expected-note code {
  font-size: 12px;
}

.missed {
  display: flex;
  flex-wrap: wrap;
  align-items: baseline;
  gap: 6px;
  margin: 2px 0 0;
  padding: 8px 10px;
  border: 1px dashed var(--line);
  border-radius: 8px;
  font-size: 12px;
  color: var(--muted);
}

.missed-title {
  font-weight: 600;
  color: var(--verdict);
}

.missed-item {
  padding: 1px 7px;
  border: 1px dashed var(--verdict);
  border-radius: 999px;
  color: var(--verdict);
  white-space: nowrap;
}

.missed-grade {
  margin-left: 5px;
  opacity: 0.7;
  font-size: 11px;
}

/* Colour and number both come from scoreColor. The number stays legible so the statement
   does not rest on colour alone. */
.score {
  margin-left: auto;
  padding: 1px 8px;
  border: 1px solid transparent;
  border-radius: 999px;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
  font-weight: 600;
  cursor: help;
}

/* Legend beside the intro rather than below it, the vertical space belongs to the
   result columns. */
.intro {
  margin-bottom: 14px;
}

@media (max-width: 1000px) {
  .intro {
    margin-bottom: 12px;
  }
}

/* One horizontal strip across the full width. Wrapping is allowed but should stay rare:
   the entries are short enough to fit on a single line at the usual desktop width. */
.legend {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 7px 20px;
  margin: 0 0 14px;
  padding: 7px 14px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--panel);
  font-size: 12px;
  color: var(--muted);
  list-style: none;
}

.legend li {
  display: flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
}

.legend .badge {
  font-size: 11px;
}

.nothing {
  margin: 0 0 16px;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-left: 3px solid var(--accent);
  border-radius: 6px;
  background: var(--panel);
  font-size: 13px;
  color: var(--muted);
}

/* The full paragraph, shown over the citation. Absolutely positioned so the card below
   does not jump, with a high z-index because it overlaps the following hits. */
.cite {
  position: relative;
}

.preview {
  display: none;
  position: absolute;
  top: calc(100% + 6px);
  left: 0;
  z-index: 5;
  width: 420px;
  max-width: 70vw;
  max-height: 320px;
  overflow-y: auto;
  padding: 12px 14px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: var(--panel);
  box-shadow: 0 10px 28px rgba(15, 23, 42, 0.16);
  font-size: 13px;
  font-weight: 400;
  line-height: 1.55;
  white-space: pre-wrap;
}

.cite:hover .preview,
.cite:focus-within .preview {
  display: block;
}

/* In the rightmost column the card would otherwise sit outside the viewport. */
.column:last-child .preview {
  left: auto;
  right: 0;
}

.heading {
  margin: 8px 0 4px;
  font-size: 13px;
  color: var(--muted);
}

.snippet {
  margin: 0;
  font-size: 14px;
}

.label {
  margin: 8px 0 0;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 11px;
  color: var(--muted);
}

.empty,
.error {
  color: var(--muted);
  font-size: 14px;
}
</style>
