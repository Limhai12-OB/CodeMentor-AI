-- G6 decision (2026-11-30, MODEL_EVALUATION.md Run #5): explanations and tutor chat default to gemma3:4b.
-- qwen3:4b returned empty answers for 9/9 explanations and 8/8 chat answers (always-on reasoning
-- exhausted the output budget). Only untouched previous defaults change; a user's choice is kept.
UPDATE model_route
SET model_name = 'gemma3:4b', updated_at = now()
WHERE task_type IN ('EXPLANATION', 'TUTOR_CHAT')
  AND model_name = 'qwen3:4b'
  AND fallback_model = 'llama3.2:3b';
