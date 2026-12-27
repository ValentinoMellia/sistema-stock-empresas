import { RequestKey } from './request-key';

it('gives each request its key, also when going back to one already tried', () => {
  const keys = new RequestKey();
  const of = (quantity: number) => keys.headersFor({ quantity })['Idempotency-Key'];
  const first = of(24);

  expect(of(30)).not.toBe(first);
  expect(of(24)).toBe(first);
  expect(new RequestKey().headersFor({ quantity: 24 })['Idempotency-Key']).not.toBe(first);
});
