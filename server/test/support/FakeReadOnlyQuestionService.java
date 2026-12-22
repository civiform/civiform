package support;

import com.google.common.collect.ImmutableList;
import services.question.ActiveAndDraftQuestions;
import services.question.ReadOnlyQuestionService;
import services.question.types.EnumeratorQuestionDefinition;
import services.question.types.NullQuestionDefinition;
import services.question.types.QuestionDefinition;

/** Wraps a list of {@link QuestionDefinition}s for testing purposes. */
public final class FakeReadOnlyQuestionService implements ReadOnlyQuestionService {

  private final ImmutableList<QuestionDefinition> questions;

  public FakeReadOnlyQuestionService(ImmutableList<QuestionDefinition> questions) {
    this.questions = questions;
  }

  @Override
  public ImmutableList<QuestionDefinition> getAllQuestions() {
    return questions;
  }

  @Override
  public ImmutableList<QuestionDefinition> getUpToDateQuestions() {
    return questions;
  }

  @Override
  public ImmutableList<EnumeratorQuestionDefinition> getAllEnumeratorQuestions() {
    return questions.stream()
        .filter(QuestionDefinition::isEnumerator)
        .map(qd -> (EnumeratorQuestionDefinition) qd)
        .collect(ImmutableList.toImmutableList());
  }

  @Override
  public ImmutableList<EnumeratorQuestionDefinition> getUpToDateEnumeratorQuestions() {
    throw new UnsupportedOperationException();
  }

  @Override
  public ActiveAndDraftQuestions getActiveAndDraftQuestions() {
    throw new UnsupportedOperationException();
  }

  @Override
  public QuestionDefinition getQuestionDefinition(long id) {
    return questions.stream()
        .filter(qd -> qd.getId() == id)
        .findAny()
        .orElseGet(() -> new NullQuestionDefinition(id));
  }
}
