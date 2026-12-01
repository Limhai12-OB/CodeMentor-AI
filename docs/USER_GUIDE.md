# CodeMentor AI — User Guide

CodeMentor turns a software project you already have into a course about that project: an overview of how it's built, explanations of its code, a learning path, lessons, quizzes and a record of your progress. Everything runs on your computer. Your code and your learning data never leave it, unless you point CodeMentor at an Ollama server on another computer yourself.

This guide is for people using CodeMentor. To install and start it, see [SETUP.md](SETUP.md).

---

## 1. Before you start

**You need:**
- CodeMentor running: open http://localhost:3000.
- **Ollama** running on the same computer, with the default models pulled (see SETUP.md). Without Ollama you can still import, browse, search and read the overview. AI features (explanations, tutor, learning paths, lessons, quizzes) need it.

**Check the AI status first.** The top bar shows *AI ready* when every task has an installed model. Click it for details, or open **Settings → AI** and press **Run health check**. Each task (tutor, explanations, lessons, quizzes, grading, embeddings) is tested with a tiny request. A missing model shows the exact `ollama pull …` command.

**Default models** (change them in Settings → AI):

| Task | Model |
|---|---|
| Explanations, tutor chat, learning paths, lessons, quiz writing | gemma3:4b |
| Deep (file and concept) explanations, quiz checking, grading | qwen2.5:7b |
| Quick tasks (summaries, coach notes) | llama3.2:3b |
| Search embeddings | bge-m3 |

The first answer after a while can take up to 30 seconds while Ollama loads a model into memory; CodeMentor says so ("Loading … into memory").

---

## 2. Import a project

**Import project** (Dashboard or My Projects) accepts:
- a **ZIP archive** of your project (up to 200 MB), or
- a **public GitHub URL** (`https://github.com/owner/repo`, optionally a branch or tag).

**What happens:** extract → scan → analyse → index. You can leave the page; progress continues and is shown when you come back. You can cancel at any time; a cancelled import leaves nothing behind.

**Safety, by design:**
- Nothing in the project is ever executed: no builds, installs, scripts or git hooks.
- Unsafe archives (paths escaping the folder, zip bombs, links) are rejected with the reason.
- Files that look like secrets (`.env`, private keys, credential files) are hidden, and secret values in other files are masked everywhere, including in what the AI sees.

**Supported:** Java (Spring Boot, JPA, REST), JavaScript and TypeScript (Express, Next.js, NestJS, React). Other files are listed and searchable, but not analysed in depth.

---

## 3. Explore the project

- **Overview:** technologies with the evidence for each (the file and line that shows it), the module structure, entry points, routes, size and complexity, and an optional AI summary built only from these facts and the README.
- **Code:** a read-only editor with an outline, code lenses and go-to-definition. Select code, or use the lenses and context menu, to ask for an explanation:
  - Explanations stream in and can be stopped.
  - Every reference to a file or line is checked against the project before it's shown; click a citation chip to jump to that code.
  - *Limited evidence* means CodeMentor found little supporting code. Treat the answer with care.
- **Search:** keyword or semantic search ("where are visits booked?"). Semantic search needs embeddings, which build in the background after import.
- **Tutor:** ask questions about the project in a conversation. Answers cite the project's code. Point at code from the editor with **Ask follow-up**.

---

## 4. Learn

1. **Learn → onboarding:** say how experienced you are, how familiar you are with the project's technologies, your goal, and (optionally) which folders matter most.
2. CodeMentor generates a **learning path**: modules and topics in a sensible order, each anchored to real code in your project. The **Learning Map** shows them with prerequisites and your progress.
3. Open a topic for its **lesson**:
   - what the concept is and why it exists here;
   - how this project implements it, with your project's own code quoted exactly;
   - a walkthrough, an analogy, common mistakes, a summary and self-checks.

   **Simpler / Deeper** regenerates it at another level. **Mark complete** (with Undo) finishes the topic.

You can regenerate the path at any time. The previous one is archived (read-only) with its progress.

---

## 5. Practise

The **Practice** tab has a quiz for each topic. Quizzes are written from that topic's code and checked before you see them: fixed quality rules, then a second model answers each question without the key, and disagreements are dropped. Generating a quiz takes about 2 minutes.

- **Question types:** multiple choice, true/false, code reading, short answer, explanation (in your own words) and debugging (what goes wrong after a shown change to your code).
- **Hints** are available on many questions. Using one is recorded but never lowers your grade.
- **Your answers** are saved as you go. Review before submitting.

**Grading:**
- Multiple choice, true/false and exact short answers are graded by code.
- Written answers are judged criterion by criterion by the local model, and the score (0, ½ or 1) is computed from those judgements. Each written grade shows its confidence and the rubric.
- If you think a grade is wrong, press **I disagree**. Disputed answers stop counting towards your knowledge estimate.
- When Ollama is off, written answers wait as *pending*; evaluate them later from the results page.

Passing a topic's quiz with 70% or more completes the topic.

**Practice weak areas** appears once some concepts need review: one quiz across the topics that cover them.

---

## 6. Track your progress

- **Dashboard:**
  - **Continue learning:** your unfinished lesson or next topic.
  - **Recommended next:** up to 3 recommendations, each with its reason.
  - **Learning progress:** topics completed per project.
  - **Recent activity:** your latest learning actions.
- **Progress tab (per project):**
  - **Topic progress:** per module.
  - **Knowledge estimate:** per concept, shown as a band: *Strong*, *Developing*, *Needs review* or *Not enough data*.
  - **Assessment history** and **learning history**.

**How to read the knowledge estimate.** It comes from your graded quiz answers on that concept:
- Recent answers count more.
- Less confident AI grades count less.
- Disputed answers don't count.
- With fewer than two answers it shows *Not enough data*.

It's a guide, not a grade: AI-evaluated answers can be wrong, and CodeMentor never claims you've "mastered" something.

**Reset progress** (Progress → ⋯) clears your topic progress, quiz attempts, estimates and history for that project, after you type its name. Paths, lessons and quizzes stay.

**Coach note** (optional, off by default in Settings → AI → Resources): a one-sentence study tip written by the quick-task model from your recommendations, labelled AI-generated.

---

## 7. Settings and privacy

- **Settings → AI:** the Ollama address, which model does which task, memory mode (Balanced, Low memory, Performance), how long models stay loaded, the health check, and loaded models (with Unload).
  - **Non-local addresses:** pointing CodeMentor at an Ollama on another computer needs confirmation, and then a permanent warning is shown, because your code is sent there.
- **Settings → Privacy:**
  - Where data is stored (one data folder on this computer).
  - Telemetry: none.
  - Every network destination CodeMentor can reach: your Ollama address, and GitHub only when you import from a URL.
- **Deleting a project** (My Projects) removes its files, analysis and learning data after you type its name.

---

## 8. Known limitations

- **AI output depends on the local model.** Explanations, lessons, quiz keys and grades can be wrong:
  - Citations are validated against your project, but the prose around them isn't.
  - Quiz keys pass automated checks, but a few may still be wrong or ambiguous. Use **I disagree**.
- **Analysis depth:** Java, JavaScript and TypeScript only. Unusual frameworks or heavy code generation may produce incomplete relations ("Inferred" and "Ambiguous" relations are marked as such).
- **Secret detection** covers key and assignment patterns and known file types. A secret written as plain prose (e.g. in a README sentence) isn't recognised.
- **Speed:** on a 16 GB computer, a quiz takes about 2 minutes and a lesson about 35 seconds. The first answer after a model unload can take up to 30 seconds.
- **One user, one computer.** There are no accounts and no sync between machines.

---

## 9. Troubleshooting

| You see | What to do |
|---|---|
| "Can't reach the CodeMentor backend" | Start the backend (SETUP.md §3). The page retries automatically |
| "Ollama isn't running" | Start Ollama (`ollama serve` or the Ollama app), then **Retry** |
| A model is missing | Run the `ollama pull …` command shown, then **Refresh** in Settings → AI |
| "Waiting for the model" | Another AI task is running; yours starts next. One generation runs at a time by default |
| A quiz couldn't be created | Try again. If it keeps failing, choose a different quiz model in Settings → AI |
| Semantic search unavailable | Embeddings are still building, or Ollama was off: **Resume indexing** on the Overview |
| Answers pending evaluation | Start Ollama, then **Evaluate now** on the results page |
