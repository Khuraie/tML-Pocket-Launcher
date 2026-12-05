import { createContext, useContext, useLayoutEffect, useMemo, type ReactNode } from 'react';
import english from './en';
import russian from '../../../../android/app/src/main/res/raw/launcher_ru.json';
import spanish from '../../../../android/app/src/main/res/raw/launcher_es.json';
import portuguese from '../../../../android/app/src/main/res/raw/launcher_pt.json';
import { translateNativeDetail } from './en-native';

export type LauncherLocale = 'zh-CN' | 'en' | 'ru' | 'es' | 'pt';
export type LanguagePreference = 'system' | LauncherLocale;
type Values = Readonly<Record<string, string | number | boolean | null | undefined>>;

export function isLanguagePreference(value: unknown): value is LanguagePreference {
  return value === 'system' || value === 'zh-CN' || value === 'en' || value === 'ru' || value === 'es' || value === 'pt';
}

export function resolveLocale(
  preference: LanguagePreference,
  languages: readonly string[],
): LauncherLocale {
  if (preference !== 'system') return preference;
  for (const language of languages) {
    const base = language.split('-')[0]?.toLowerCase();
    if (base === 'zh') return 'zh-CN';
    if (base === 'en') return 'en';
    if (base === 'ru' || base === 'es' || base === 'pt') return base;
  }
  return 'en';
}

const catalogs: Partial<Record<LauncherLocale, Record<string, string>>> = { ru: russian, es: spanish, pt: portuguese };

function createTranslation(locale: LauncherLocale) {
  const overrides = catalogs[locale];
  return {
    locale,
    t(source: string, values?: Values): string {
      let message = source;
      if (overrides && Object.hasOwn(overrides, source) && overrides[source]) message = overrides[source];
      else if (locale !== 'zh-CN') {
        message = Object.hasOwn(english, source) ? english[source] : translateNativeDetail(source, overrides);
      }
      return values
        ? message.replace(/\{([A-Za-z]\w*)\}/g, (placeholder, name: string) =>
            Object.hasOwn(values, name) ? String(values[name] ?? '') : placeholder,
          )
        : message;
    },
  };
}

const TranslationContext = createContext(createTranslation('zh-CN'));

export function TranslationProvider({
  locale,
  children,
}: {
  locale: LauncherLocale;
  children: ReactNode;
}) {
  const translation = useMemo(() => createTranslation(locale), [locale]);
  useLayoutEffect(() => {
    document.documentElement.lang = locale;
  }, [locale]);
  return <TranslationContext.Provider value={translation}>{children}</TranslationContext.Provider>;
}

export function useTranslation() {
  return useContext(TranslationContext);
}
