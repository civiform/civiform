package models;

import static com.google.common.base.Preconditions.checkNotNull;

import com.google.common.collect.ImmutableList;
import io.ebean.Database;
import io.ebean.Transaction;
import io.ebean.TxScope;
import jakarta.persistence.Table;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * This is just a global constant of the list of models we have so we can truncate them in tests.
 */
public final class Models {
  private static final ImmutableList<String> RELATIONAL_TABLES =
      ImmutableList.of("programs_categories", "versions_programs", "versions_questions");

  private static final ImmutableList<Class<? extends BaseModel>> MODELS =
      ImmutableList.of(
          AccountModel.class,
          ApiKeyModel.class,
          ApiBridgeConfigurationModel.class,
          ApplicantModel.class,
          ApplicationModel.class,
          ApplicationEventModel.class,
          CategoryModel.class,
          PersistedDurableJobModel.class,
          ProgramModel.class,
          QuestionModel.class,
          StoredFileModel.class,
          TrustedIntermediaryGroupModel.class,
          VersionModel.class,
          SettingsGroupModel.class,
          ApplicationStatusesModel.class,
          GeoJsonDataModel.class);

  private static final String TRUNCATE_SQL =
      "TRUNCATE TABLE "
          + Stream.concat(
                  RELATIONAL_TABLES.stream(),
                  MODELS.stream()
                      .map(model -> checkNotNull(model.getAnnotation(Table.class)).name()))
              .collect(Collectors.joining(", "))
          + " CASCADE";

  /**
   * Truncate all Ebean model tables and relational join tables in a single SQL statement.
   *
   * <p>Runs in its own committed transaction (matching {@link Database#truncate}) so ACCESS
   * EXCLUSIVE locks are released immediately even when called inside an outer transaction that
   * subsequently queries a truncated table on another thread/connection (e.g., {@code
   * DevToolsController#truncateTables}).
   */
  public static void truncate(Database database) {
    try (Transaction transaction = database.beginTransaction(TxScope.requiresNew())) {
      database.sqlUpdate(TRUNCATE_SQL).execute();
      transaction.commit();
    }
  }
}
