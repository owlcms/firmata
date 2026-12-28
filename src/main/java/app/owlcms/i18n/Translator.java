/*******************************************************************************
 * Copyright © 2009-present Jean-François Lamy
 *
 * Licensed under the Non-Profit Open Software License version 3.0  ("NPOSL-3.0")
 * License text at https://opensource.org/licenses/NPOSL-3.0
 *******************************************************************************/
package app.owlcms.i18n;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.time.temporal.TemporalAccessor;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.commons.text.StringEscapeUtils;
import org.slf4j.LoggerFactory;
import org.supercsv.io.CsvListReader;
import org.supercsv.io.ICsvListReader;
import org.supercsv.prefs.CsvPreference;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.i18n.I18NProvider;

import app.owlcms.utils.HtmlSanitizer;
import app.owlcms.utils.ResourceWalker;
import ch.qos.logback.classic.Logger;

/**
 * Translations for the user interface, copied from the OWLCMS Translator without its download functions.
 * <p>
 * The texts come from {@code i18n/translation4.csv}, which has the format of the OWLCMS file but only the keys of this
 * program.
 */
public class Translator implements I18NProvider {

	private static final long serialVersionUID = 1L;
	private static final Logger logger = (Logger) LoggerFactory.getLogger(Translator.class);
	private static final String TRANSLATIONS = "/i18n/translation4.csv";

	/** texts by language code ("en", "fr_CA"), in the order of the columns */
	private static Map<String, Map<String, String>> bundles;

	/** when set, the language of all browsers */
	private static Locale forcedLocale;

	/** Language of a task that runs without a current UI. */
	private static final ScopedValue<Locale> TASK_LOCALE = ScopedValue.newInstance();

	@SuppressWarnings("deprecation") // Locale constructors are deprecated in Java 19+.
	public static Locale createLocale(String localeString) {
		String[] parts = localeString.split("_");
		return parts.length == 1 ? new Locale(parts[0])
		        : parts.length == 2 ? new Locale(parts[0], parts[1]) : new Locale(parts[0], parts[1], parts[2]);
	}

	/**
	 * The language for translations that do not specify one. In order: the locale bound for the current task, the
	 * forced locale, the locale of the current UI (page code and every {@code ui.access} block), English.
	 */
	public static Locale getLocale() {
		if (TASK_LOCALE.isBound()) {
			return TASK_LOCALE.get();
		}
		if (forcedLocale != null) {
			return forcedLocale;
		}
		UI ui = UI.getCurrent();
		if (ui != null && ui.getLocale() != null) {
			return ui.getLocale();
		}
		return Locale.ENGLISH;
	}

	/** Runs the task with the given language, for work that has no current UI. */
	public static void withLocale(Locale locale, Runnable task) {
		ScopedValue.where(TASK_LOCALE, locale != null ? locale : getLocale()).run(task);
	}

	public static boolean isRTL(Locale locale) {
		return "ar".contentEquals(locale.getLanguage()) || "he".contentEquals(locale.getLanguage())
		        || "fa".contentEquals(locale.getLanguage());
	}

	/** Uses the same language for all browsers; null to follow each browser. */
	public static void setForcedLocale(Locale locale) {
		forcedLocale = locale;
	}

	/** Forces the texts to be read again. */
	public static synchronized void reset() {
		bundles = null;
	}

	public static String translate(String key) {
		return translate(key, getLocale(), new Object[0]);
	}

	public static String translate(String key, Object... params) {
		return translate(key, getLocale(), params);
	}

	public static String translate(String key, Locale locale) {
		return translate(key, locale, new Object[0]);
	}

	public static String translate(String key, Locale locale, Object... params) {
		Locale language = locale != null ? locale : getLocale();
		setPageDirection(language);
		String value = find(key, language);
		if (value == null) {
			logger.warn("missing translation key {}", key);
			return "!" + key;
		}
		return params.length > 0 ? format(value, params) : value;
	}

	@Override
	public List<Locale> getProvidedLocales() {
		return forcedLocale != null ? List.of(forcedLocale)
		        : getBundles().keySet().stream().map(Translator::createLocale).toList();
	}

	@Override
	public String getTranslation(String key, Locale locale, Object... params) {
		return translate(key, locale, params);
	}

	/** Arabic and Hebrew pages read from right to left */
	private static void setPageDirection(Locale locale) {
		UI ui = UI.getCurrent();
		if (ui != null) {
			ui.getPage().executeJs("document.body.setAttribute('dir', $0)", isRTL(locale) ? "rtl" : "ltr");
		}
	}

	/** the text for the language and country, else for the language, else in English */
	private static String find(String key, Locale locale) {
		Map<String, Map<String, String>> all = getBundles();
		for (String code : new String[] { locale.toString(), locale.getLanguage(), "en" }) {
			Map<String, String> bundle = all.get(code);
			String value = bundle != null ? bundle.get(key) : null;
			if (value != null) {
				return value;
			}
		}
		return null;
	}

	private static String format(String pattern, Object... params) {
		// single quotes must be doubled. If already doubled in the input, fix back.
		pattern = pattern.replaceAll("'", "''");
		pattern = pattern.replaceAll("''''", "''");
		return MessageFormat.format(pattern, cleanParams(params));
	}

	/**
	 * Translations are trusted and may contain markup, but inserted values are data: strip any tags from them so they
	 * can never become markup wherever the message is shown.
	 */
	private static Object[] cleanParams(Object[] params) {
		Object[] cleaned = new Object[params.length];
		for (int i = 0; i < params.length; i++) {
			Object p = params[i];
			if (p == null || p instanceof Number || p instanceof Date || p instanceof TemporalAccessor
			        || p instanceof Boolean) {
				cleaned[i] = p;
			} else {
				cleaned[i] = HtmlSanitizer.toPlainText(p.toString());
			}
		}
		return cleaned;
	}

	private static synchronized Map<String, Map<String, String>> getBundles() {
		if (bundles == null) {
			bundles = load(TRANSLATIONS);
		}
		return bundles;
	}

	private static Map<String, Map<String, String>> load(String name) {
		String text = read(name);
		if (text == null) {
			throw new IllegalStateException(name + " not found");
		}
		Map<String, Map<String, String>> loaded = new LinkedHashMap<>();
		try (ICsvListReader reader = new CsvListReader(new StringReader(text), CsvPreference.STANDARD_PREFERENCE)) {
			List<String> header = reader.read();
			header.stream().skip(1).forEach(language -> loaded.put(language, new LinkedHashMap<>()));
			List<String> row;
			while ((row = reader.read()) != null) {
				for (int i = 1; i < header.size() && i < row.size(); i++) {
					String value = row.get(i) != null ? StringEscapeUtils.unescapeJava(row.get(i).trim()) : "";
					if (!value.isEmpty()) {
						loaded.get(header.get(i)).put(row.get(0), value);
					}
				}
			}
		} catch (IOException e) {
			throw new IllegalStateException("cannot read " + name, e);
		}
		return loaded;
	}

	/** a file in the local configuration directory replaces the one delivered with the program */
	private static String read(String name) {
		try (InputStream stream = ResourceWalker.getResourceAsStream(name)) {
			if (stream == null) {
				return null;
			}
			String text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
			return text.startsWith("\uFEFF") ? text.substring(1) : text;
		} catch (FileNotFoundException e) {
			return null;
		} catch (IOException e) {
			throw new IllegalStateException("cannot read " + name, e);
		}
	}
}
