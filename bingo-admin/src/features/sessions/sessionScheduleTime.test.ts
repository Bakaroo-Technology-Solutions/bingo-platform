import { describe, expect, it } from "vitest";
import { ethiopianDateInputToGregorianDate, formatEthiopianDateInput } from "../../utils/ethiopianDateTime";
import { formatDateTimeLocal, getDefaultEthiopianScheduleTime, resolveEthiopianScheduleTime } from "./sessionScheduleTime";

describe("getDefaultEthiopianScheduleTime", () => {
  it("uses the same default instant for the date and time across Ethiopian midnight", () => {
    expect(
      getDefaultEthiopianScheduleTime(
        "Africa/Addis_Ababa",
        new Date("2026-01-01T20:55:00.001Z"),
      ),
    ).toEqual({
      scheduledDate: "2018-04-24",
      scheduledTime: "00:00",
    });
  });

  it("round-trips an instant through the device-local schedule inputs", () => {
    const expectedInstant = new Date("2027-01-15T01:30:00.000Z");
    const localDateTime = formatDateTimeLocal(expectedInstant, "America/New_York");
    const scheduledDate = formatEthiopianDateInput(`${localDateTime.slice(0, 10)}T12:00:00Z`);
    const scheduledTime = localDateTime.slice(11, 16);
    const resolved = resolveEthiopianScheduleTime(
      scheduledDate,
      scheduledTime,
      "America/New_York",
      new Date("2026-01-01T00:00:00.000Z"),
    );

    expect(ethiopianDateInputToGregorianDate(scheduledDate)).toBe("2027-01-14");
    expect(resolved.instant?.toISOString()).toBe(expectedInstant.toISOString());
  });
});
