# Run the hunt on your Windows PC with a local model

Your PC runs the daily hunt and uses your local Qwen model as a free second opinion. The server keeps signing and publishing the catalogue.

1. Install Node.js 20 or newer, then clone the repo (`git clone https://github.com/ShaonInTheCloud/ShaonInTheCloud`).
2. Start the model server. In **LM Studio**, load the Qwen model, open the Developer tab and click *Start Server* (address `http://localhost:1234/v1`). **Ollama** serves on `http://localhost:11434/v1` by itself.
3. Copy `hunt.env.example` to `hunt.env` here. Fill in `SUPABASE_SERVICE_ROLE_KEY` (Supabase → Project Settings → API) and `LOCAL_LLM_MODEL` (the name shown in LM Studio, or in `ollama list`).
4. Test it: `powershell -ExecutionPolicy Bypass -File run-hunt.ps1`. The last line reports `judged_by_local_model`.
5. Make it daily: run the `schtasks` line at the top of `run-hunt.ps1`.

**What the model decides.** It is asked only about borderline pages, and only to answer yes or no:
- "yes" promotes a page only if the page also shows gambling wording;
- "no" rejects a page only if it shows none.

So a page that tries to talk the model into an answer can't get a site blocked, and clear cases never wait for it. Page excerpts go only to the model on your PC and are never stored.
