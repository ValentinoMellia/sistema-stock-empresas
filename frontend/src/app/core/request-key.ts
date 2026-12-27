/**
 * The key that lets the server recognize a request it already did. Trying again the same thing
 * repeats the key, so a sale is not taken out twice when only the answer was lost.
 */
export class RequestKey {
  private key = '';
  private sent = '';

  headersFor(body: object): { 'Idempotency-Key': string } {
    const sent = JSON.stringify(body);
    if (sent !== this.sent) {
      this.key = uuid();
      this.sent = sent;
    }
    return { 'Idempotency-Key': this.key };
  }
}

/** crypto.randomUUID() only exists with https: this also works when trying it from a phone. */
function uuid(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
  return hex.replace(/^(.{8})(.{4})(.{4})(.{4})/, '$1-$2-$3-$4-');
}
