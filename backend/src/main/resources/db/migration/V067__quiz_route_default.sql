-- G8 decision (2026-12-01, MODEL_EVALUATION.md Run #7): quiz generation defaults to gemma3:4b, verified
-- by qwen2.5:7b (a different model family, ASSESSMENT_ENGINE §4.3). qwen3:4b generated 0/14 quizzes
-- (always-on reasoning exhausted the output budget). Only the untouched previous default changes.
UPDATE model_route
SET model_name = 'gemma3:4b', updated_at = now()
WHERE task_type = 'QUIZ_GENERATION'
  AND model_name = 'qwen3:4b'
  AND fallback_model = 'qwen2.5:7b';
