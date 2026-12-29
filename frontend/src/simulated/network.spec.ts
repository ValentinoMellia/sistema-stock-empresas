import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { forgetEverything, network, simulatedApi } from './simulated-api';

type Page<T> = { content: T[] };
type News = Page<{ product: string; isNew: boolean }>;

/** The network and its news have to refuse and hide what the real server does. */
describe('simulatedApi: network', () => {
  let http: HttpClient;

  beforeEach(() => {
    network.wait = 0;
    forgetEverything();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([simulatedApi]))],
    });
    http = TestBed.inject(HttpClient);
  });

  // The filters go apart: the simulated server does not read them from the address.
  const ask = <T = unknown>(
    method: string,
    path: string,
    body?: object,
    params?: Record<string, string | number>,
  ) => firstValueFrom(http.request<T>(method, `/api/v1${path}`, { body, params }));
  const signIn = (email: string) =>
    ask('POST', '/session', { email, password: 'a made-up password' });
  const refused = (question: Promise<unknown>) =>
    question.then(
      () => 'It was accepted',
      (error) => [error.status, error.error.code],
    );
  const invite = (companyId: number) => ask('POST', '/network/members', { companyId });
  const takeOut = (companyId: number, params?: Record<string, string>) =>
    ask('DELETE', `/network/members/${companyId}`, undefined, params);
  const members = async () =>
    (await ask<Page<{ companyId: number; status: string }>>('GET', '/network/members')).content;
  const news = async (params?: Record<string, number>) =>
    (await ask<News>('GET', '/news', undefined, params)).content;
  const products = async () => (await news()).map(({ product }) => product);
  const markAllSeen = () => ask('PUT', '/news/seen', { lastSeenId: 999_999 });
  const suspend = async (companyId: number) => {
    await signIn('plataforma@example.com');
    await ask('POST', `/platform/companies/${companyId}/suspend`, { reason: 'A test' });
  };

  it('answers an invitation with its row, and puts the newest one first', async () => {
    await signIn('admin@distribuidora.example');

    expect(await invite(4)).toEqual({
      ...{ companyId: 4, company: 'Mayorista del Sur', type: 'DISTRIBUTOR', status: 'INVITED' },
    });
    expect((await members())[0].companyId).toBe(4);
  });

  it('does not invite the own company, nor one that is not there', async () => {
    await suspend(4);
    await signIn('admin@distribuidora.example');

    expect(await refused(invite(1))).toEqual([400, 'VALIDATION_ERROR']);
    expect(await refused(invite(999))).toEqual([404, 'NOT_FOUND']);
    expect(await refused(invite(4))).toEqual([404, 'NOT_FOUND']);
  });

  it('takes out only who is as it was seen', async () => {
    await signIn('admin@distribuidora.example');

    expect(await refused(takeOut(2))).toEqual([400, 'VALIDATION_ERROR']);
    expect(await refused(takeOut(2, { status: 'INVITED' }))).toEqual([409, 'INVALID_STATUS']);
    expect((await members()).map(({ companyId }) => companyId)).toContain(2);

    await takeOut(2, { status: 'ACTIVE' });
    expect(await refused(takeOut(2, { status: 'ACTIVE' }))).toEqual([404, 'NOT_FOUND']);
  });

  it('hides the news of a supplier that is suspended', async () => {
    await signIn('admin@kiosco.example');
    await ask('POST', '/memberships/61/accept');
    expect(await products()).toContain('Yerba 1 kg');

    await suspend(4);
    await signIn('admin@kiosco.example');

    expect(await products()).not.toContain('Yerba 1 kg');
    expect(await products()).toContain('Gaseosa cola 2,25 L');
  });

  it('does not mark as seen the news of a supplier that is suspended', async () => {
    await suspend(1);
    await signIn('admin@kiosco.example');
    await markAllSeen();

    await signIn('plataforma@example.com');
    await ask('POST', '/platform/companies/1/reactivate');
    await signIn('admin@kiosco.example');

    expect((await news())[0]).toMatchObject({ product: 'Gaseosa cola 2,25 L', isNew: true });
  });

  it('hides the news of a supplier that stopped selling, and does not mark them', async () => {
    const settings = (sellsToCompanies: boolean) =>
      ask('PUT', '/company/settings', { type: 'RETAILER', sellsToCompanies, delivers: false });
    await signIn('admin@almacen.example');
    await settings(true);
    const { id: networkId } = await ask<{ id: number }>('POST', '/network', { name: 'Don Pepe' });
    await invite(2);
    await signIn('admin@kiosco.example');
    await ask('POST', `/memberships/${networkId}/accept`);
    await signIn('admin@almacen.example');
    const product = await ask<{ id: number; version: number }>('POST', '/products', {
      ...{ code: 'P-1', name: 'Pan casero', barcode: '7791234500116', price: 500 },
    });
    await ask('PUT', `/products/${product.id}/publication`, {
      ...{ published: true, version: product.version },
    });
    await signIn('admin@kiosco.example');
    expect(await products()).toContain('Pan casero');

    await signIn('admin@almacen.example');
    await settings(false);
    await signIn('admin@kiosco.example');

    expect(await products()).not.toContain('Pan casero');

    await markAllSeen();
    await signIn('admin@almacen.example');
    await settings(true);
    await signIn('admin@kiosco.example');
    expect((await news())[0]).toMatchObject({ product: 'Pan casero', isNew: true });
  });

  it('does not mark as seen what did not happen yet', async () => {
    await signIn('admin@kiosco.example');
    await markAllSeen();
    expect((await news()).some(({ isNew }) => isNew)).toBe(false);

    await signIn('admin@distribuidora.example');
    const { version } = await ask<{ version: number }>('GET', '/products/10');
    await ask('PUT', '/products/10/price', { price: 1600, version });
    await signIn('admin@kiosco.example');

    expect((await news())[0]).toMatchObject({ product: 'Gaseosa cola 2,25 L', isNew: true });
  });

  it('gives the news of one network, only to who is in it', async () => {
    await signIn('admin@kiosco.example');

    expect(await news({ networkId: 60 })).toHaveLength(4);
    // Invited, but not in it yet.
    expect(await refused(news({ networkId: 61 }))).toEqual([404, 'NOT_FOUND']);
    expect(await refused(news({ networkId: 999 }))).toEqual([404, 'NOT_FOUND']);
  });
});
