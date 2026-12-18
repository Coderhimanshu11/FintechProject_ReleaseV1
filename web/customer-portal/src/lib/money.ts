/**
 * Money handling for the browser.
 *
 * The backend speaks minor units in a 64-bit integer and never floating point. This file
 * exists so the frontend does not undo that discipline the moment a number crosses the
 * wire. Three rules:
 *
 *  1. Amounts stay integers end to end. `12.30` is never a number in this codebase;
 *     it is `1230` minor units, formatted for display at the very last moment.
 *  2. Parsing user input goes through {@link parseAmountToMinor}, which works on the
 *     decimal *string* rather than `parseFloat(x) * 100` — the latter turns "19.99" into
 *     1998.9999999999998, which floors to 1998 and quietly loses a cent per transaction.
 *  3. Nothing here rounds. Rounding is a backend decision with regulatory implications;
 *     the frontend's job is to display exactly what the backend said.
 */

/** Minor units per major unit, by currency. Most are 100; some genuinely are not. */
const MINOR_UNITS: Readonly<Record<string, number>> = {
  USD: 100,
  EUR: 100,
  GBP: 100,
  INR: 100,
  // Zero-decimal currencies: ¥1 is 1 minor unit, not 100. Assuming 100 everywhere
  // would display ¥1,000 as ¥10.00.
  JPY: 1,
  KRW: 1,
  // Three-decimal currencies.
  BHD: 1000,
  KWD: 1000,
};

export function minorUnitsPer(currency: string): number {
  return MINOR_UNITS[currency.toUpperCase()] ?? 100;
}

export function decimalPlaces(currency: string): number {
  const per = minorUnitsPer(currency);
  return per === 1 ? 0 : per === 1000 ? 3 : 2;
}

/**
 * Formats minor units for display.
 *
 * Uses integer division rather than `minor / 100` so a large balance cannot lose
 * precision: beyond 2^53 minor units a float division silently starts rounding, and
 * account balances are exactly the place you do not want that.
 */
export function formatMoney(
  minor: number | bigint,
  currency: string,
  options: { showSign?: boolean; locale?: string } = {},
): string {
  const { showSign = false, locale = 'en-US' } = options;
  const per = BigInt(minorUnitsPer(currency));
  const value = BigInt(minor);
  const negative = value < 0n;
  const absolute = negative ? -value : value;

  const whole = absolute / per;
  const fraction = absolute % per;
  const places = decimalPlaces(currency);

  const wholeFormatted = new Intl.NumberFormat(locale).format(whole);
  const fractionFormatted =
    places === 0 ? '' : `.${fraction.toString().padStart(places, '0')}`;

  const symbol = currencySymbol(currency);
  const sign = negative ? '-' : showSign ? '+' : '';
  return `${sign}${symbol}${wholeFormatted}${fractionFormatted}`;
}

/** Formats without a currency symbol — for inputs and tables that carry their own header. */
export function formatAmount(minor: number | bigint, currency: string): string {
  return formatMoney(minor, currency).replace(/^([+-]?)[^\d]*/, '$1');
}

const SYMBOLS: Readonly<Record<string, string>> = {
  USD: '$',
  EUR: '€',
  GBP: '£',
  INR: '₹',
  JPY: '¥',
  KRW: '₩',
};

export function currencySymbol(currency: string): string {
  return SYMBOLS[currency.toUpperCase()] ?? `${currency.toUpperCase()} `;
}

export class InvalidAmountError extends Error {}

/**
 * Parses user input into minor units, exactly.
 *
 * Works on the string rather than the float: `Math.round(parseFloat('19.99') * 100)`
 * happens to be right, but `parseFloat('0.29') * 100` is 28.999999999999996 and the
 * same pattern applied with a floor loses a cent. Splitting on the decimal point and
 * treating each side as an integer cannot be wrong.
 */
export function parseAmountToMinor(input: string, currency: string): number {
  const trimmed = input.trim().replace(/[\s,]/g, '');
  if (trimmed === '') {
    throw new InvalidAmountError('Enter an amount');
  }
  if (!/^-?\d*(\.\d*)?$/.test(trimmed)) {
    throw new InvalidAmountError('Amount must be a number');
  }

  const negative = trimmed.startsWith('-');
  const unsigned = negative ? trimmed.slice(1) : trimmed;
  const [wholePart = '', fractionPart = ''] = unsigned.split('.');
  const places = decimalPlaces(currency);

  if (fractionPart.length > places) {
    throw new InvalidAmountError(
      places === 0
        ? `${currency.toUpperCase()} amounts cannot have decimals`
        : `Amount cannot have more than ${places} decimal places`,
    );
  }
  if (wholePart === '' && fractionPart === '') {
    throw new InvalidAmountError('Enter an amount');
  }

  const whole = wholePart === '' ? 0 : Number(wholePart);
  const fraction = fractionPart.padEnd(places, '0');
  const minor = whole * minorUnitsPer(currency) + (fraction === '' ? 0 : Number(fraction));

  if (!Number.isSafeInteger(minor)) {
    throw new InvalidAmountError('Amount is too large');
  }
  return negative ? -minor : minor;
}

/** Sums minor-unit amounts. Integers only, so this is exact by construction. */
export function sumMinor(amounts: readonly number[]): number {
  return amounts.reduce((total, amount) => total + amount, 0);
}
