package app.owlcms.i18n;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.junit.Test;

public class TranslatorTest {

	private static final Pattern LOOKUP = Pattern.compile("Translator\\.translate\\(\"([^\"]+)\"");

	private static List<String> keysOfTheUserInterface() throws IOException {
		String view = Files.readString(Path.of("src/main/java/app/owlcms/firmata/ui/MainView.java"),
		        StandardCharsets.UTF_8);
		return new ArrayList<>(LOOKUP.matcher(view).results().map(m -> m.group(1)).distinct().toList());
	}

	@Test
	public void everyKeyOfTheUserInterfaceHasATextInEveryLanguage() throws IOException {
		List<String> keys = keysOfTheUserInterface();
		assertTrue(keys.size() > 30);
		for (Locale locale : new Translator().getProvidedLocales()) {
			for (String key : keys) {
				assertFalse(locale + " " + key, Translator.translate(key, locale).startsWith("!"));
			}
		}
	}

	@Test
	public void theLanguageIsUsedAndRegionsInheritIt() {
		assertEquals("Start Device", Translator.translate("Firmata.StartDevice", Locale.ENGLISH));
		assertEquals("Démarrer le dispositif", Translator.translate("Firmata.StartDevice", Locale.CANADA_FRENCH));
		assertNotEquals("Start Device", Translator.translate("Firmata.StartDevice", Translator.createLocale("he")));
		// a language that is not provided gets English
		assertEquals("Start Device", Translator.translate("Firmata.StartDevice", Translator.createLocale("sw")));
	}

	@Test
	public void valuesAreInsertedInTextsWithApostrophes() {
		assertEquals("Impossible d'ouvrir le fichier de configuration : abc",
		        Translator.translate("Firmata.CannotOpenConfiguration", Locale.FRENCH, "abc"));
		// numbers follow the usage of MessageFormat, and markup in inserted values is removed
		assertEquals("Device detection failed: oops",
		        Translator.translate("Firmata.DetectionFailed", Locale.ENGLISH, "<b>oops</b>"));
	}

	@Test
	public void theForcedLanguageReplacesAllOthers() {
		try {
			Translator.setForcedLocale(Translator.createLocale("fr"));
			assertEquals("Démarrer le dispositif", Translator.translate("Firmata.StartDevice"));
			assertEquals(List.of(Locale.FRENCH), new Translator().getProvidedLocales());
		} finally {
			Translator.setForcedLocale(null);
		}
	}

	@Test
	public void theMissingKeyShows() {
		assertEquals("!Firmata.NoSuchKey", Translator.translate("Firmata.NoSuchKey", Locale.ENGLISH));
	}
}
