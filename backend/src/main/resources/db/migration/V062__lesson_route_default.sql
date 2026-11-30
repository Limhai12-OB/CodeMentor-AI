-- G5 decision (2026-11-30, MODEL_EVALUATION.md Run #4): learning paths default to gemma3:4b.
-- qwen3:4b's always-on reasoning used the whole output budget in 3/3 live path generations.
-- Only the untouched previous default is changed; a model the user chose stays as it is.
UPDATE model_route
SET model_name = 'gemma3:4b', fallback_model = 'qwen3:4b', updated_at = now()
WHERE task_type = 'LESSON_GENERATION'
  AND model_name = 'qwen3:4b'
  AND fallback_model = 'gemma3:4b';
