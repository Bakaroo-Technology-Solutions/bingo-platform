import i18n from "../i18n";

type EthiopianDate = {
  year: number;
  month: number;
  day: number;
};

export type EthiopianTimePeriod = "daytime" | "nighttime";

export type EthiopianTime = {
  hour: number;
  minute: number;
  period: EthiopianTimePeriod;
};

const englishMonths = [
  "Meskerem",
  "Tikimt",
  "Hidar",
  "Tahsas",
  "Tir",
  "Yekatit",
  "Megabit",
  "Miazia",
  "Ginbot",
  "Sene",
  "Hamle",
  "Nehase",
  "Pagume",
];

const amharicMonths = [
  "መስከረም",
  "ጥቅምት",
  "ኅዳር",
  "ታኅሣሥ",
  "ጥር",
  "የካቲት",
  "መጋቢት",
  "ግንቦት",
  "ሰኔ",
  "ሐምሌ",
  "ነሐሴ",
  "ጳጉሜ",
];

export function ethiopianMonthName(month: number): string {
  const months = isAmharic() ? amharicMonths : englishMonths;
  return months[month - 1] ?? "";
}

function isAmharic(): boolean {
  return i18n.resolvedLanguage === "am" || i18n.language === "am";
}

export function resolveEffectiveCalendar(language: unknown, preference: unknown): "ETHIOPIAN" | "GREGORIAN" {
  if (preference === "ETHIOPIAN" || preference === "GREGORIAN") return preference;
  return language === "am" || language === "ti" ? "ETHIOPIAN" : "GREGORIAN";
}

export function currentCalendarPreference(): "ETHIOPIAN" | "GREGORIAN" {
  try {
    const raw = window.sessionStorage.getItem("bingo-admin-session");
    const user = raw ? (JSON.parse(raw) as { user?: { preferredLanguage?: unknown; preferredCalendar?: unknown } }).user : undefined;
    return resolveEffectiveCalendar(user?.preferredLanguage ?? i18n.resolvedLanguage, user?.preferredCalendar);
  } catch { return resolveEffectiveCalendar(i18n.resolvedLanguage, "AUTO"); }
}

function formatGregorianInEthiopia(value: string | number | Date, fallback: string): string {
  const instant = asDate(value);
  if (!instant) return fallback;
  const wall = ethiopiaWallTime(instant);
  return new Intl.DateTimeFormat(isAmharic() ? "am-ET" : "en-GB", {
    day: "numeric", month: "short", year: "numeric", timeZone: "UTC",
  }).format(wall);
}

function asDate(value: string | number | Date): Date | null {
  const date = value instanceof Date ? value : new Date(value);
  return Number.isFinite(date.getTime()) ? date : null;
}

// API fields backed by java.time.Instant are UTC instants. Jackson normally
// emits Z; keep legacy offset-free datetime values on that contract in UTC.
function asInstant(value: string | number | Date): Date | null {
  if (typeof value !== "string") return asDate(value);
  const timestamp = /^\d{4}-\d{2}-\d{2}T/.test(value) && !/(?:Z|[+-]\d{2}:?\d{2})$/i.test(value)
    ? `${value}Z`
    : value;
  return asDate(timestamp);
}

function ethiopiaWallTime(instant: Date): Date {
  return new Date(instant.getTime() + 3 * 60 * 60 * 1000);
}

export function ethiopianCalendarDate(
  value: string | number | Date,
): EthiopianDate | null {
  const instant = asInstant(value);
  if (!instant) return null;

  const wall = ethiopiaWallTime(instant);
  const julianDay =
    Math.floor(
      Date.UTC(wall.getUTCFullYear(), wall.getUTCMonth(), wall.getUTCDate()) /
        86_400_000,
    ) + 2_440_588;
  const days = julianDay - 1_723_856;
  const remainder = ((days % 1_461) + 1_461) % 1_461;
  const dayOfYear = (remainder % 365) + 365 * Math.floor(remainder / 1_460);

  return {
    year:
      4 * Math.floor(days / 1_461) +
      Math.floor(remainder / 365) -
      Math.floor(remainder / 1_460),
    month: Math.floor(dayOfYear / 30) + 1,
    day: (dayOfYear % 30) + 1,
  };
}

export function formatEthiopianDate(
  value: string | number | Date,
  fallback = "—",
): string {
  if (currentCalendarPreference() === "GREGORIAN") return formatGregorianInEthiopia(value, fallback);
  const date = ethiopianCalendarDate(value);
  if (!date) return fallback;
  const amharic = isAmharic();
  return `${date.day} ${ethiopianMonthName(date.month)} ${date.year} ${amharic ? "ዓ.ም." : "E.C."}`;
}

export function formatDualCalendarDateTime(value: string | number | Date, fallback = "—", timeZone = getDeviceTimeZone()): string {
  const instant = asInstant(value);
  if (!instant) return fallback;
  const selected = currentCalendarPreference();
  const other = selected === "ETHIOPIAN" ? "GREGORIAN" : "ETHIOPIAN";
  const selectedName = isAmharic()
    ? selected === "ETHIOPIAN" ? "የኢትዮጵያ" : "ጎርጎርያን"
    : selected === "ETHIOPIAN" ? "Ethiopian" : "Gregorian";
  const otherName = isAmharic()
    ? other === "ETHIOPIAN" ? "የኢትዮጵያ" : "ጎርጎርያን"
    : other === "ETHIOPIAN" ? "Ethiopian" : "Gregorian";
  const localDateParts = new Intl.DateTimeFormat("en-CA", {
    year: "numeric", month: "2-digit", day: "2-digit", timeZone,
  }).formatToParts(instant);
  const getPart = (type: string) => localDateParts.find((part) => part.type === type)?.value ?? "";
  const localDate = `${getPart("year")}-${getPart("month")}-${getPart("day")}`;
  const otherDate = other === "ETHIOPIAN"
    ? (() => {
        const date = ethiopianCalendarDate(`${localDate}T12:00:00Z`);
        if (!date) return fallback;
        return `${date.day} ${ethiopianMonthName(date.month)} ${date.year} ${isAmharic() ? "ዓ.ም." : "E.C."}`;
      })()
    : new Intl.DateTimeFormat(isAmharic() ? "am-ET" : i18n.resolvedLanguage === "ti" ? "ti-ET" : "en-GB", {
        year: "numeric", month: "short", day: "numeric", timeZone: "UTC",
      }).format(new Date(`${localDate}T12:00:00Z`));
  return `${selectedName}: ${formatDateTimeInTimeZone(instant, timeZone, fallback)} · ${otherName}: ${otherDate}`;
}

export function formatEthiopianDateInput(
  value: string | number | Date,
  fallback = "",
): string {
  const date = ethiopianCalendarDate(value);
  if (!date) return fallback;
  return `${String(date.year).padStart(4, "0")}-${String(date.month).padStart(2, "0")}-${String(date.day).padStart(2, "0")}`;
}

export function formatEthiopianNumericDate(
  value: string | number | Date,
  fallback = "—",
): string {
  if (currentCalendarPreference() === "GREGORIAN") {
    const instant = asDate(value);
    if (!instant) return fallback;
    const wall = ethiopiaWallTime(instant);
    return `${String(wall.getUTCDate()).padStart(2, "0")}-${String(wall.getUTCMonth() + 1).padStart(2, "0")}-${wall.getUTCFullYear()}`;
  }
  const date = ethiopianCalendarDate(value);
  if (!date) return fallback;
  return `${String(date.day).padStart(2, "0")}-${String(date.month).padStart(2, "0")}-${String(date.year).padStart(4, "0")}`;
}

export function ethiopianDateInputToGregorianDate(
  value: string,
): string | null {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) return null;

  const [, yearValue, monthValue, dayValue] = match;
  const year = Number(yearValue);
  const month = Number(monthValue);
  const day = Number(dayValue);
  if (month < 1 || month > 13 || day < 1 || day > 30) return null;

  const julianDay =
    1_723_856 + 365 * year + Math.floor(year / 4) + 30 * (month - 1) + day - 1;
  const candidate = new Date((julianDay - 2_440_588) * 86_400_000);
  const converted = ethiopianCalendarDate(candidate);
  if (
    !converted ||
    converted.year !== year ||
    converted.month !== month ||
    converted.day !== day
  ) {
    return null;
  }
  return candidate.toISOString().slice(0, 10);
}

export function formatEthiopianTime(
  value: string | number | Date,
  fallback = "—",
): string {
  const instant = asInstant(value);
  if (!instant) return fallback;

  const wall = ethiopiaWallTime(instant);
  const hour = wall.getUTCHours();
  const twelveHour = (hour + 6) % 12 || 12;
  const period = isAmharic()
    ? hour >= 6 && hour < 18
      ? "ቀን"
      : "ሌሊት"
    : hour >= 6 && hour < 18
      ? "daytime"
      : "nighttime";
  return `${twelveHour}:${String(wall.getUTCMinutes()).padStart(2, "0")} ${period}`;
}

export function getDeviceTimeZone(): string {
  return Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC";
}

export function formatDateTimeInTimeZone(
  value: string | number | Date,
  timeZone: string,
  fallback = "—",
): string {
  const instant = asInstant(value);
  if (!instant) return fallback;

  try {
    const locale = isAmharic() ? "am-ET" : i18n.resolvedLanguage === "ti" ? "ti-ET" : "en-GB";
    const localDateParts = new Intl.DateTimeFormat("en-CA", {
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
      timeZone,
    }).formatToParts(instant);
    const part = (type: string) =>
      localDateParts.find((item) => item.type === type)?.value ?? "";
    const localDate = `${part("year")}-${part("month")}-${part("day")}`;
    const date = currentCalendarPreference() === "ETHIOPIAN"
      ? formatEthiopianDate(`${localDate}T12:00:00Z`, fallback)
      : new Intl.DateTimeFormat(locale, {
          year: "numeric",
          month: "short",
          day: "numeric",
          timeZone,
        }).format(instant);
    const timeParts = new Intl.DateTimeFormat(locale, {
      hour: "numeric",
      minute: "2-digit",
      hourCycle: "h12",
      timeZone,
      timeZoneName: "short",
    }).formatToParts(instant);
    const timePart = (type: string) => timeParts.find((item) => item.type === type)?.value ?? "";
    const dayPeriod = timePart("dayPeriod");
    const zoneName = timePart("timeZoneName") || new Intl.DateTimeFormat("en", {
      timeZone,
      timeZoneName: "longOffset",
    }).formatToParts(instant).find((item) => item.type === "timeZoneName")?.value || "UTC";
    const time = `${timePart("hour")}:${timePart("minute")} ${isAmharic() || i18n.resolvedLanguage === "ti" ? dayPeriod : dayPeriod.toUpperCase()} ${zoneName}`.trim();
    return `${date} · ${time}`;
  } catch {
    return fallback;
  }
}

export function formatDeviceDateTime(
  value: string | number | Date,
  fallback = "—",
): string {
  return formatDateTimeInTimeZone(value, getDeviceTimeZone(), fallback);
}

export function formatDeviceDate(
  value: string | number | Date,
  fallback = "—",
  timeZone = getDeviceTimeZone(),
): string {
  const instant = asInstant(value);
  if (!instant) return fallback;
  try {
    const locale = isAmharic() ? "am-ET" : i18n.resolvedLanguage === "ti" ? "ti-ET" : "en-GB";
    const parts = new Intl.DateTimeFormat("en-CA", {
      year: "numeric", month: "2-digit", day: "2-digit", timeZone,
    }).formatToParts(instant);
    const part = (type: string) => parts.find((item) => item.type === type)?.value ?? "";
    const localDate = `${part("year")}-${part("month")}-${part("day")}`;
    return currentCalendarPreference() === "ETHIOPIAN"
      ? formatEthiopianDate(`${localDate}T12:00:00Z`, fallback)
      : new Intl.DateTimeFormat(locale, {
          year: "numeric", month: "short", day: "numeric", timeZone: "UTC",
        }).format(new Date(`${localDate}T12:00:00Z`));
  } catch {
    return fallback;
  }
}

export function ethiopianTimeParts(value: string): EthiopianTime | null {
  const match = /^(\d{2}):(\d{2})$/.exec(value);
  if (!match) return null;

  const hour = Number(match[1]);
  const minute = Number(match[2]);
  if (hour > 23 || minute > 59) return null;

  return {
    hour: (hour + 6) % 12 || 12,
    minute,
    period: hour >= 6 && hour < 18 ? "daytime" : "nighttime",
  };
}

export function ethiopianTimeToLocal(
  hour: number,
  minute: number,
  period: EthiopianTimePeriod,
): string | null {
  if (!Number.isInteger(hour) || hour < 1 || hour > 12 || !Number.isInteger(minute) || minute < 0 || minute > 59) {
    return null;
  }

  const localHour = ((hour % 12) + (period === "daytime" ? 6 : 18)) % 24;
  return `${String(localHour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`;
}

export function formatEthiopianDateTime(
  value: string | number | Date,
  fallback = "—",
): string {
  return formatDeviceDateTime(value, fallback);
}
