package com.codementor.ai;

/** AI task types; each is routed to a configurable model (MODEL_ROUTING.md §3, PRD FR-133). */
public enum TaskType {
  TUTOR_CHAT("Tutor chat"),
  EXPLANATION("Explanations"),
  EXPLANATION_DEEP("Deep explanations"),
  LESSON_GENERATION("Lessons & paths"),
  QUIZ_GENERATION("Quiz generation"),
  QUIZ_VERIFICATION("Quiz verification"),
  ANSWER_EVALUATION("Answer evaluation"),
  QUICK_TASK("Quick tasks"),
  EMBEDDING("Embeddings");

  private final String label;

  TaskType(String label) {
    this.label = label;
  }

  public String label() {
    return label;
  }

  public boolean isEmbedding() {
    return this == EMBEDDING;
  }
}
