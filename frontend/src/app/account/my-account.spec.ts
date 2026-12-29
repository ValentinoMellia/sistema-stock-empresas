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

  it('turns the double check on without asking for anything', async () => {
    const { press, asked, has, text, dialog } = await open('OPERATOR');
    press('Activar');
    expect(dialog()).toBeNull();
    const on = await asked(TWO_FACTOR, 'PUT');
    expect(on.request.body).toEqual({ enabled: true });
    on.flush(null);

    await vi.waitFor(() => expect(has('Desactivar')).toBe(true));
    expect(text()).toContain('te vamos a pedir un código');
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

  describe('turning the double check off', () => {
    const PASSWORD = 'a made-up password';

    async function openDialog() {
      const screen = await open('OPERATOR');
      TestBed.inject(Session).update({ twoFactor: true });
      await screen.stable();
      screen.press('Desactivar');
      await screen.stable();
      return screen;
    }

    async function send() {
      const screen = await openDialog();
      screen.write('Tu contraseña', PASSWORD);
      screen.press('Desactivar');
      return { ...screen, request: await screen.asked(TWO_FACTOR, 'PUT') };
    }

    it('asks for the password, and sends it', async () => {
      const { request, dialog, has, text } = await send();
      expect(request.request.body).toEqual({ enabled: false, password: PASSWORD });
      request.flush(null);

      await vi.waitFor(() => expect(dialog()).toBeNull());
      expect(has('Activar')).toBe(true);
      expect(text()).toContain('Está apagada.');
    });

    it('sends nothing without the password', async () => {
      const { server, press, box, dialog, stable } = await openDialog();
      press('Desactivar');
      await stable();

      server.expectNone(TWO_FACTOR);
      expect(dialog()?.textContent).toContain('Escribí tu contraseña.');
      expect(document.activeElement).toBe(box('Tu contraseña'));
    });

    it('says that the password is wrong next to it, and the session goes on', async () => {
      const { request, dialog, box } = await send();
      request.flush({ code: 'BAD_CREDENTIALS' }, { status: 401, statusText: 'Unauthorized' });

      const field = () => box('Tu contraseña').closest('app-field');
      await vi.waitFor(() =>
        expect(field()?.textContent).toContain('La contraseña no es correcta.'),
      );
      expect(document.activeElement).toBe(box('Tu contraseña'));
      expect(dialog()?.open).toBe(true);
      expect(dialog()?.querySelector('[role=alert]')).toBeNull();
      expect(TestBed.inject(Session).user()?.twoFactor).toBe(true);
    });

    it('says how long to wait after too many mistakes', async () => {
      const { request, dialog } = await send();
      request.flush(
        { code: 'TOO_MANY_REQUESTS' },
        { status: 429, statusText: 'Error', headers: { 'Retry-After': '840' } },
      );

      await vi.waitFor(() =>
        expect(dialog()?.querySelector('[role=alert]')?.textContent).toContain(
          'Probá de nuevo en 14 minutos.',
        ),
      );
      expect(dialog()?.open).toBe(true);
    });

    it('does not ask to try again when the lost answer had turned it off', async () => {
      const { request, asked, dialog, text } = await send();
      request.error(new ProgressEvent('error'));
      (await asked(SESSION)).flush({ ...ME, twoFactor: false });

      await vi.waitFor(() => expect(dialog()).toBeNull());
      expect(text()).toContain('Está apagada.');
      // The button now turns it on: trying again would undo what was done.
      expect(text()).not.toContain('Probá de nuevo');
    });

    it('says that it is still on when the lost answer had not turned it off', async () => {
      const { request, asked, dialog, has, text } = await send();
      request.error(new ProgressEvent('error'));
      (await asked(SESSION)).flush({ ...ME, twoFactor: true });

      await vi.waitFor(() => expect(dialog()).toBeNull());
      expect(text()).toContain('No pudimos completar la operación.');
      expect(text()).toContain('Está activada');
      expect(has('Desactivar')).toBe(true);
    });

    // Each mistake counts for the limit of the account.
    it('sends the password once when Enter is pressed twice', async () => {
      const { write, dialog, server } = await openDialog();
      write('Tu contraseña', PASSWORD);
      const form = dialog()!.querySelector('form')!;
      form.requestSubmit();
      form.requestSubmit();

      // Fails if there is more than one.
      await vi.waitFor(() => server.expectOne({ method: 'PUT', url: TWO_FACTOR }));
      server.expectNone(TWO_FACTOR);
    });

    it('does not say how it is when nobody knows, and takes the person there', async () => {
      const { request, asked, dialog, text } = await send();
      request.error(new ProgressEvent('error'));
      (await asked(SESSION)).error(new ProgressEvent('error'));

      await vi.waitFor(() => expect(dialog()).toBeNull());
      expect(text()).not.toContain('Está');
      expect(document.activeElement?.tagName).toBe('P');
      expect(document.activeElement?.textContent).toBe('No sabemos si está activada.');
    });

    it('forgets the password when it is closed', async () => {
      const { write, press, box, dialog, server } = await openDialog();
      write('Tu contraseña', PASSWORD);
      press('Cancelar');
      await vi.waitFor(() => expect(dialog()).toBeNull());
      server.expectNone(TWO_FACTOR);

      press('Desactivar');
      expect(box('Tu contraseña').value).toBe('');
    });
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
