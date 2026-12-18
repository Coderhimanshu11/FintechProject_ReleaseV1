import { describe, expect, it } from 'vitest';
import {
  formatMoney,
  InvalidAmountError,
  parseAmountToMinor,
  sumMinor,
} from './money';

describe('formatMoney', () => {
  it('formats minor units as a decimal amount', () => {
    expect(formatMoney(1230, 'USD')).toBe('$12.30');
    expect(formatMoney(0, 'USD')).toBe('$0.00');
    expect(formatMoney(5, 'USD')).toBe('$0.05');
  });

  it('groups thousands', () => {
    expect(formatMoney(123456789, 'USD')).toBe('$1,234,567.89');
  });

  it('renders negatives with the sign outside the symbol', () => {
    expect(formatMoney(-2500, 'USD')).toBe('-$25.00');
  });

  it('respects zero-decimal currencies', () => {
    // Assuming 100 minor units everywhere would show this as ¥10.00.
    expect(formatMoney(1000, 'JPY')).toBe('¥1,000');
  });

  it('respects three-decimal currencies', () => {
    expect(formatMoney(1234, 'KWD')).toBe('KWD 1.234');
  });

  it('does not lose precision on very large balances', () => {
    // Beyond 2^53 a float division silently rounds. Integer division does not.
    expect(formatMoney(9007199254740993n, 'USD')).toBe('$90,071,992,547,409.93');
  });

  it('can show an explicit plus for credits', () => {
    expect(formatMoney(2500, 'USD', { showSign: true })).toBe('+$25.00');
  });
});

describe('parseAmountToMinor', () => {
  it('parses whole and fractional amounts exactly', () => {
    expect(parseAmountToMinor('12.30', 'USD')).toBe(1230);
    expect(parseAmountToMinor('12', 'USD')).toBe(1200);
    expect(parseAmountToMinor('0.05', 'USD')).toBe(5);
  });

  it('parses the values that float arithmetic gets wrong', () => {
    // parseFloat('0.29') * 100 === 28.999999999999996, which floors to 28.
    expect(parseAmountToMinor('0.29', 'USD')).toBe(29);
    expect(parseAmountToMinor('19.99', 'USD')).toBe(1999);
    expect(parseAmountToMinor('1.10', 'USD')).toBe(110);
    expect(parseAmountToMinor('8.20', 'USD')).toBe(820);
  });

  it('pads a short fraction rather than misreading it', () => {
    // "1.5" is a dollar fifty, not a dollar five.
    expect(parseAmountToMinor('1.5', 'USD')).toBe(150);
  });

  it('tolerates thousands separators and whitespace', () => {
    expect(parseAmountToMinor(' 1,234.56 ', 'USD')).toBe(123456);
  });

  it('accepts a leading decimal point', () => {
    expect(parseAmountToMinor('.75', 'USD')).toBe(75);
  });

  it('rejects more precision than the currency has', () => {
    expect(() => parseAmountToMinor('1.234', 'USD')).toThrow(InvalidAmountError);
    expect(() => parseAmountToMinor('1.5', 'JPY')).toThrow(InvalidAmountError);
  });

  it('rejects non-numeric input', () => {
    expect(() => parseAmountToMinor('abc', 'USD')).toThrow(InvalidAmountError);
    expect(() => parseAmountToMinor('1.2.3', 'USD')).toThrow(InvalidAmountError);
    expect(() => parseAmountToMinor('', 'USD')).toThrow(InvalidAmountError);
    expect(() => parseAmountToMinor('.', 'USD')).toThrow(InvalidAmountError);
  });

  it('rejects amounts beyond safe integer range', () => {
    expect(() => parseAmountToMinor('999999999999999999', 'USD')).toThrow(
      InvalidAmountError,
    );
  });

  it('round-trips through formatMoney', () => {
    for (const input of ['0.01', '19.99', '1234.56', '0.29']) {
      const minor = parseAmountToMinor(input, 'USD');
      expect(formatMoney(minor, 'USD')).toBe(
        `$${Number(input).toLocaleString('en-US', {
          minimumFractionDigits: 2,
          maximumFractionDigits: 2,
        })}`,
      );
    }
  });
});

describe('sumMinor', () => {
  it('sums exactly', () => {
    // The classic float failure: 0.1 + 0.2 !== 0.3. In minor units it is 10 + 20 === 30.
    expect(sumMinor([10, 20])).toBe(30);
  });

  it('returns zero for an empty list', () => {
    expect(sumMinor([])).toBe(0);
  });
});
