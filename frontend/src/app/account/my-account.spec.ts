import { TestBed } from '@angular/core/testing';
import { Role, Session } from '../core/session';
import { CONFLICT, openScreen } from '../../testing/screen';
import { MyAccount } from './my-account';

const ROUTES = [{ path: 'account', component: MyAccount }];
const SETTINGS = '/api/v1/company/settings';
const TWO_FACTOR = '/api/v1/session/two-factor';
const SESSION = '/api/v1/session';
const ME = {
  ...{
    name: 'Ana Pérez',
    role: 'OPERATOR',
    company: 'Distribuidora Norte',
    sellsToCompanies: false,
  },
  twoFactor: false,
};
const KIOSK = { type: 'RETAILER', sellsToCompanies: false, delivers: false };

const open = (role: Role) => openScreen(ROUTES, '/account', { role, sells: false });

async function openAdmin() {
  const screen = await open('ADMIN');
  (await screen.asked(SETTINGS)).flush(KIOSK);
  await screen.stable();
  return screen;
}

describe('MyAccount', () => {
  it.each(['OPERATOR', 'SUPERVISOR', 'PLATFORM_ADMIN'] as const)(
    'does not show the company to a %s',
    async (role) => {
      const { server, text } = await open(role);

      expect(text()).toContain('Ana Pérez');
      expect(text()).not.toContain('Tu empresa');
      server.expectNone(SETTINGS);
    },
  );

  it('turns the double check on, and then off', async () => {
    const { press, asked, has, text, stable } = await open('OPERATOR');
    press('Activar');
    const on = await asked(TWO_FACTOR, 'PUT');
    expect(on.request.body).toEqual({ enabled: true });
    on.flush(null);
    await vi.waitFor(() => expect(has('Desactivar')).toBe(true));
    expect(text()).toContain('te vamos a pedir un código');

    press('Desactivar');
    const off = await asked(TWO_FACTOR, 'PUT');
    expect(off.request.body).toEqual({ enabled: false });
    off.flush(null);
    await stable();
    await vi.waitFor(() => expect(has('Activar')).toBe(true));
  });

  it('does not say that it is on when it failed', async () => {
    const { press, asked, has, text } = await open('OPERATOR');
    press('Activar');
    (await asked(TWO_FACTOR, 'PUT')).flush(null, { status: 500, statusText: 'Error' });
    (await asked(SESSION)).flush(ME);

    await vi.waitFor(() => expect(text()).toContain('No pudimos completar la operación.'));
    expect(has('Activar')).toBe(true);
  });

  it('asks how it is when the answer was lost', async () => {
    const { press, asked, has, text } = await open('OPERATOR');
    press('Activar');
    (await asked(TWO_FACTOR, 'PUT')).error(new ProgressEvent('error'));
    (await asked(SESSION)).flush({ ...ME, twoFactor: true });

    await vi.waitFor(() => expect(has('Desactivar')).toBe(true));
    expect(text()).toContain('Está activada');
  });

  it('does not say how it is while nobody knows', async () => {
    const { press, asked, has, text } = await open('OPERATOR');
    press('Activar');
    (await asked(TWO_FACTOR, 'PUT')).error(new ProgressEvent('error'));
    (await asked(SESSION)).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(has('Probar de nuevo')).toBe(true));
    expect(text()).not.toContain('Está apagada');
    expect(text()).not.toContain('Está activada');
    expect(TestBed.inject(Session).user()?.twoFactor).toBeUndefined();

    press('Probar de nuevo');
    (await asked(SESSION)).flush({ ...ME, twoFactor: true });
    await vi.waitFor(() => expect(text()).toContain('Está activada'));
  });

  it('changes the company, and the rest of the web knows if it sells', async () => {
    const { box, press, asked, text, stable } = await openAdmin();
    expect(box('Tipo').value).toBe('RETAILER');
    box('Tipo').value = 'DISTRIBUTOR';
    box('Tipo').dispatchEvent(new Event('change'));
    box('Le vendo a otras empresas').click();
    press('Guardar cambios');
    const request = await asked(SETTINGS, 'PUT');
    const changed = { type: 'DISTRIBUTOR', sellsToCompanies: true, delivers: false };
    expect(request.request.body).toEqual(changed);
    request.flush(changed);

    await vi.waitFor(() => expect(text()).toContain('Guardamos los cambios.'));
    expect(TestBed.inject(Session).user()?.sellsToCompanies).toBe(true);

    box('Llevo la mercadería').click();
    await stable();
    expect(text()).not.toContain('Guardamos los cambios.');
  });

  it('asks if the company sells when the answer was lost', async () => {
    const { box, press, asked } = await openAdmin();
    box('Le vendo a otras empresas').click();
    press('Guardar cambios');
    (await asked(SETTINGS, 'PUT')).error(new ProgressEvent('error'));
    (await asked(SESSION)).flush({ ...ME, role: 'ADMIN', sellsToCompanies: true });

    await vi.waitFor(() => expect(TestBed.inject(Session).user()?.sellsToCompanies).toBe(true));
  });

  it('explains what is missing to stop selling, and keeps what was chosen', async () => {
    const { box, press, asked, text } = await openAdmin();
    box('Llevo la mercadería').click();
    press('Guardar cambios');
    (await asked(SETTINGS, 'PUT')).flush({ code: 'OPEN_PURCHASES' }, CONFLICT);

    await vi.waitFor(() => expect(text()).toContain('Hay pedidos sin terminar.'));
    expect(box('Llevo la mercadería').checked).toBe(true);
  });

  it('can be used although the company did not load', async () => {
    const { asked, has, stable } = await open('ADMIN');
    (await asked(SETTINGS)).flush(null, { status: 500, statusText: 'Error' });
    await stable();

    expect(has('Activar')).toBe(true);
    expect(has('Probar de nuevo')).toBe(true);
  });
});
