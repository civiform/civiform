package services.settings;

import static com.google.common.base.Preconditions.checkNotNull;
import static services.settings.SettingMode.ADMIN_WRITEABLE;
import static services.settings.SettingsService.CIVIFORM_SETTINGS_ATTRIBUTE_KEY;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSortedMap;
import com.typesafe.config.Config;
import com.typesafe.config.ConfigException;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import play.mvc.Http;

/** Provides behavior for {@link SettingsManifest}. */
public abstract class AbstractSettingsManifest {
  public static final String FEATURE_FLAG_SETTING_SECTION_NAME = "Feature Flags";

  private final Config config;
  private static final Logger logger = LoggerFactory.getLogger("SettingsManifest");

  public AbstractSettingsManifest(Config config) {
    this.config = checkNotNull(config);
  }

  /**
   * Returns a map containing the names of the settings in the "Feature Flags" section mapped to
   * their current values.
   */
  public ImmutableSortedMap<String, Boolean> getAllFeatureFlagsSorted(Http.RequestHeader request) {
    ImmutableSortedMap.Builder<String, Boolean> map = ImmutableSortedMap.naturalOrder();

    for (SettingDescription settingDescription : getAllFeatureFlagsSettingDescriptions()) {
      String name = settingDescription.variableName();
      map.put(name, getBool(name, request));
    }

    return map.build();
  }

  public ImmutableList<SettingDescription> getAllSettingDescriptions() {
    return getSections().values().stream()
        .flatMap(section -> getSettingDescriptions(section).stream())
        .collect(ImmutableList.toImmutableList());
  }

  protected ImmutableList<SettingDescription> getAllAdminWriteableSettingDescriptions() {
    return getSections().values().stream()
        .flatMap(section -> getSettingDescriptions(section).stream())
        .filter(settingDescription -> settingDescription.settingMode().equals(ADMIN_WRITEABLE))
        .collect(ImmutableList.toImmutableList());
  }

  private ImmutableList<SettingDescription> getAllFeatureFlagsSettingDescriptions() {
    return Optional.of(getSections())
        .map(m -> m.get(FEATURE_FLAG_SETTING_SECTION_NAME))
        .map(this::getSettingDescriptions)
        .orElseGet(ImmutableList::of);
  }

  private ImmutableList<SettingDescription> getSettingDescriptions(SettingsSection section) {
    ImmutableList.Builder<SettingDescription> result = ImmutableList.builder();

    result.addAll(section.settings());
    for (SettingsSection subsection : section.subsections()) {
      result.addAll(getSettingDescriptions(subsection));
    }

    return result.build();
  }

  public abstract ImmutableMap<String, SettingsSection> getSections();

  /**
   * Retrieve a string representation of the setting suitable for display in the UI from the request
   * attributes or HOCON config.
   */
  public Optional<String> getSettingDisplayValue(
      Http.RequestHeader request, SettingDescription settingDescription) {
    return switch (settingDescription.settingType()) {
      case BOOLEAN ->
          Optional.of(
              String.valueOf(getBool(settingDescription, request)).toUpperCase(Locale.ROOT));
      case INT -> getInt(settingDescription, request).map(String::valueOf);
      case LIST_OF_STRINGS ->
          getListOfStrings(settingDescription, request).map(list -> String.join(", ", list));
      case ENUM, STRING -> getString(settingDescription, request).map(String::valueOf);
    };
  }

  /**
   * Retrieve a string representation of the setting's default value, suitable for display in the
   * UI. The default is the value from the HOCON config, ignoring any admin-set value stored in the
   * request attributes. Formatted the same way as {@link #getSettingDisplayValue} so the two can be
   * compared.
   */
  public Optional<String> getSettingDefaultDisplayValue(SettingDescription settingDescription) {
    return switch (settingDescription.settingType()) {
      case BOOLEAN ->
          Optional.of(
              String.valueOf(getBool(settingDescription.variableName())).toUpperCase(Locale.ROOT));
      case INT -> getInt(settingDescription).map(String::valueOf);
      case LIST_OF_STRINGS ->
          getListOfStrings(settingDescription).map(list -> String.join(", ", list));
      case ENUM, STRING -> getString(settingDescription).map(String::valueOf);
    };
  }

  /**
   * Retrieve a string representation of the setting suitable for JSON serialization from HOCON
   * config.
   */
  public Optional<String> getSettingSerializationValue(SettingDescription settingDescription) {
    return switch (settingDescription.settingType()) {
      case BOOLEAN -> getBool(settingDescription).map(String::valueOf);
      case INT -> getInt(settingDescription).map(String::valueOf);
      case LIST_OF_STRINGS ->
          getListOfStrings(settingDescription).map(list -> String.join(",", list));
      case ENUM, STRING -> getString(settingDescription).map(String::valueOf);
    };
  }

  /**
   * Gets the config value for the given setting. If the setting is found in the stored writeable
   * settings, the value from the database is returned. Otherwise the value from the application
   * {@link Config} is used.
   */
  private boolean getBool(SettingDescription settingDescription, Http.RequestHeader request) {
    return getBool(settingDescription.variableName(), request);
  }

  protected boolean getBool(String variableName, Http.RequestHeader request) {
    var optionalWritableSettings = request.attrs().getOptional(CIVIFORM_SETTINGS_ATTRIBUTE_KEY);
    if (optionalWritableSettings.isEmpty()) {
      logger.warn("Settings not found on request when looking up value for {}", variableName);
    }

    return optionalWritableSettings
        .map(s -> s.get(variableName))
        .map(s -> s.equals("true"))
        .orElseGet(() -> getBool(variableName));
  }

  protected Optional<Boolean> getBool(SettingDescription settingDescription) {
    return getConfigVal(config::getBoolean, getHoconName(settingDescription));
  }

  public boolean getBool(String variableName) {
    return getConfigVal(config::getBoolean, getHoconName(variableName)).orElse(false);
  }

  protected Optional<String> getString(
      SettingDescription settingDescription, Http.RequestHeader request) {
    return getString(settingDescription.variableName(), request);
  }

  protected Optional<String> getString(String variableName, Http.RequestHeader request) {
    var optionalWritableSettings = request.attrs().getOptional(CIVIFORM_SETTINGS_ATTRIBUTE_KEY);
    if (optionalWritableSettings.isEmpty()) {
      logger.warn("Settings not found on request when looking up value for {}", variableName);
    }

    return optionalWritableSettings.map(s -> s.get(variableName)).or(() -> getString(variableName));
  }

  protected Optional<String> getString(SettingDescription settingDescription) {
    return getConfigVal(config::getString, getHoconName(settingDescription));
  }

  protected Optional<String> getString(String variableName) {
    return getConfigVal(config::getString, getHoconName(variableName));
  }

  protected Optional<Integer> getInt(
      SettingDescription settingDescription, Http.RequestHeader request) {
    return getInt(settingDescription.variableName(), request);
  }

  protected Optional<Integer> getInt(String variableName, Http.RequestHeader request) {
    var optionalWritableSettings = request.attrs().getOptional(CIVIFORM_SETTINGS_ATTRIBUTE_KEY);
    if (optionalWritableSettings.isEmpty()) {
      logger.warn("Settings not found on request when looking up value for {}", variableName);
    }

    return optionalWritableSettings
        .map(s -> s.get(variableName))
        .map(Integer::parseInt)
        .or(() -> getInt(variableName));
  }

  protected Optional<Integer> getInt(SettingDescription settingDescription) {
    return getConfigVal(config::getInt, getHoconName(settingDescription));
  }

  protected Optional<Integer> getInt(String variableName) {
    return getConfigVal(config::getInt, getHoconName(variableName));
  }

  protected Optional<ImmutableList<String>> getListOfStrings(
      SettingDescription settingDescription, Http.RequestHeader request) {
    return getListOfStrings(settingDescription.variableName(), request);
  }

  protected Optional<ImmutableList<String>> getListOfStrings(
      String variableName, Http.RequestHeader request) {
    var optionalWritableSettings = request.attrs().getOptional(CIVIFORM_SETTINGS_ATTRIBUTE_KEY);
    if (optionalWritableSettings.isEmpty()) {
      logger.warn("Settings not found on request when looking up value for {}", variableName);
    }

    return optionalWritableSettings
        .map(map -> map.get(variableName))
        .map(s -> ImmutableList.copyOf(Splitter.on(",").split(s)))
        .or(() -> getListOfStrings(variableName));
  }

  protected Optional<ImmutableList<String>> getListOfStrings(
      SettingDescription settingDescription) {
    return getConfigVal(
        name -> ImmutableList.copyOf(config.getStringList(name)), getHoconName(settingDescription));
  }

  protected Optional<ImmutableList<String>> getListOfStrings(String variableName) {
    return getConfigVal(
        name -> ImmutableList.copyOf(config.getStringList(name)), getHoconName(variableName));
  }

  private <T> Optional<T> getConfigVal(Function<String, T> configGetter, String hoconName) {
    try {
      return Optional.of(configGetter.apply(hoconName));
    } catch (ConfigException.Missing e) {
      return Optional.empty();
    }
  }

  private static String getHoconName(String variableName) {
    return variableName.toLowerCase(Locale.ROOT);
  }

  private static String getHoconName(SettingDescription settingDescription) {
    return getHoconName(settingDescription.variableName());
  }
}
