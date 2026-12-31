import { emptyStates } from '../../testing/screen';
import { CONFLICT, openScreen, pageOf, paramsOf } from '../../testing/screen';
import { RegisteredCompanies } from './registered-companies';

const ROUTES = [{ path: 'platform/companies', component: RegisteredCompanies }];
const COMPANIES = '/api/v1/platform/companies';
const KIOSK = {
  ...{ id: 2, name: 'Kiosco Don Pepe', cuit: '20123456786', type: 'RETAILER' },
  ...{ createdAt: '2026-01-10T12:00:00Z', suspended: false, suspensionReason: null },
};
const STOPPED = { ...KIOSK, suspended: true, suspensionReason: 'Datos falsos' };

async function open(company: object = KIOSK, query = '') {
  const screen = await openScreen(ROUTES, `/platform/companies${query}`, {
    role: 'PLATFORM_ADMIN',
  });
  const request = await screen.asked(COMPANIES);
  request.flush(pageOf([company]));
  await screen.stable();
  return { ...screen, params: paramsOf(request) };
}

describe('RegisteredCompanies', () => {
  it('shows only what belongs to each company', async () => {
    const { text, params, element } = await open(STOPPED);

    expect(params).toEqual({ page: '0' });
    ['Kiosco Don Pepe', '20-12345678-6', 'Comercio', 'Suspendida', 'Datos falsos'].forEach((part) =>
      expect(text()).toContain(part),
    );
    expect(element().querySelectorAll('tbody a').length).toBe(0);
  });

  it('searches, and filters by state', async () => {
    const { params } = await open(KIOSK, '?q=pepe&status=suspended');

    expect(params).toEqual({ q: 'pepe', suspended: 'true', page: '0' });
  });

  it('suspends with a reason, and only with one', async () => {
    const { press, write, asked, text, server, stable } = await open();
    press('Suspender a Kiosco Don Pepe');
    press('Suspender');
    expect(text()).toContain('Escribí el motivo.');
    server.expectNone(`${COMPANIES}/2/suspend`);

    write('Motivo', 'Datos falsos');
    press('Suspender');
    const request = await asked(`${COMPANIES}/2/suspend`, 'POST');
    expect(request.request.body).toEqual({ reason: 'Datos falsos' });
    request.flush(STOPPED);
    (await asked(COMPANIES)).flush(pageOf([STOPPED]));
    await stable();

    expect(text()).toContain('Kiosco Don Pepe quedó suspendida.');
    expect(document.activeElement?.tagName).toBe('APP-BANNER');
  });

  it('brings a company back', async () => {
    const { press, asked, text, stable } = await open(STOPPED);
    press('Reactivar a Kiosco Don Pepe');
    press('Reactivar');
    (await asked(`${COMPANIES}/2/reactivate`, 'POST')).flush(KIOSK);
    (await asked(COMPANIES)).flush(pageOf([KIOSK]));
    await stable();

    expect(text()).toContain('Kiosco Don Pepe ya puede volver a trabajar.');
  });

  it('shows how it is now when somebody else was faster', async () => {
    const { press, write, asked, dialog, has, element, stable } = await open();
    press('Suspender a Kiosco Don Pepe');
    write('Motivo', 'Datos falsos');
    press('Suspender');
    (await asked(`${COMPANIES}/2/suspend`, 'POST')).flush({ code: 'INVALID_STATUS' }, CONFLICT);
    (await asked(COMPANIES)).flush(pageOf([STOPPED]));
    await stable();

    expect(dialog()).toBeNull();
    expect(element().querySelector('[role=alert]')?.textContent).toContain('Mirá cómo quedó');
    expect(has('Reactivar a Kiosco Don Pepe')).toBe(true);
  });

  it('reads the list again when nobody knows if it was done', async () => {
    const { press, asked, text, has, element, stable } = await open(STOPPED);
    press('Reactivar a Kiosco Don Pepe');
    press('Reactivar');
    (await asked(`${COMPANIES}/2/reactivate`, 'POST')).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(text()).toContain('No pudimos completar la operación.'));
    press('Volver');
    (await asked(COMPANIES)).flush(pageOf([KIOSK]));
    await stable();

    expect(has('Suspender a Kiosco Don Pepe')).toBe(true);
    expect(element().querySelector('[role=alert]')?.textContent).toContain('No sabemos si se hizo');
  });

  it('filters by those who can work, and offers to clear when there are none', async () => {
    const { element, asked, has, text, stable } = await open();
    const select = element().querySelector('select')!;
    select.value = 'active';
    select.dispatchEvent(new Event('change'));
    const request = await asked(COMPANIES);
    expect(paramsOf(request)).toEqual({ suspended: 'false', page: '0' });
    request.flush(pageOf([]));
    await stable();

    expect(text()).toContain('No encontramos nada con esos filtros');
    expect(has('Limpiar filtros')).toBe(true);
  });
});

describe('A platform with nothing', () => {
  it.each([
    ['', 'Todavía no hay empresas registradas', 'Cuando una se registre, va a aparecer acá.', ''],
    ['?q=x', 'No encontramos nada con esos filtros', '', 'Limpiar filtros'],
  ])('shows the empty state with "%s"', async (query, heading, explanation, action) => {
    const { asked, element, stable } = await openScreen(ROUTES, `/platform/companies${query}`, {
      role: 'PLATFORM_ADMIN',
    });
    (await asked(COMPANIES)).flush(pageOf([]));
    await stable();

    expect(emptyStates(element())).toEqual([[heading, explanation, action]]);
  });
});
