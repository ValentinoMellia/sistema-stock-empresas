import { emptyStates } from '../../testing/screen';
import { CONFLICT, CREATED, openScreen, pageOf, paramsOf } from '../../testing/screen';
import { MyNetwork } from './my-network';

const ROUTES = [{ path: 'team/network', component: MyNetwork }];
const NETWORK = '/api/v1/network';
const MEMBERS = `${NETWORK}/members`;
const COMPANIES = '/api/v1/companies';
const MISSING = { status: 404, statusText: 'Not Found' };
const member = (companyId: number, company: string, status: string) => ({
  ...{ companyId, company, type: 'RETAILER', status },
});
const LIST = [member(2, 'Kiosco Don Pepe', 'ACTIVE'), member(3, 'Almacén Rosa', 'INVITED')];
const PLAZA = { id: 5, name: 'Kiosco La Plaza', type: 'RETAILER', delivers: false };

const open = (sells = true) => openScreen(ROUTES, '/team/network', { role: 'ADMIN', sells });

async function openNetwork(members: object[] = LIST, totalElements = members.length) {
  const screen = await open();
  (await screen.asked(NETWORK)).flush({ id: 60, name: 'Avisos Norte' });
  const { content, page } = pageOf(members);
  (await screen.asked(MEMBERS)).flush({ content, page: { ...page, totalElements } });
  await screen.stable();
  return screen;
}

describe('MyNetwork', () => {
  it('creates the network of a company that has none', async () => {
    const { asked, write, press, text, stable, server } = await open();
    (await asked(NETWORK)).flush({ code: 'NOT_FOUND' }, MISSING);
    await stable();
    server.expectNone((request) => request.url === MEMBERS);
    press('Crear mi red');
    expect(text()).toContain('Escribí un nombre.');

    write('Nombre', 'Avisos Norte');
    press('Crear mi red');
    const request = await asked(NETWORK, 'POST');
    expect(request.request.body).toEqual({ name: 'Avisos Norte' });
    request.flush({ id: 60, name: 'Avisos Norte' }, CREATED);
    (await asked(NETWORK)).flush({ id: 60, name: 'Avisos Norte' });
    (await asked(MEMBERS)).flush(pageOf([]));
    await stable();

    expect(text()).toContain('Todavía no invitaste a nadie');
    expect(document.activeElement?.tagName).toBe('APP-BANNER');
  });

  it('shows the network when somebody else created it first', async () => {
    const { asked, write, press, text, element, stable } = await open();
    (await asked(NETWORK)).flush({ code: 'NOT_FOUND' }, MISSING);
    await stable();
    write('Nombre', 'Otro nombre');
    press('Crear mi red');
    (await asked(NETWORK, 'POST')).flush({ code: 'NETWORK_EXISTS' }, CONFLICT);
    (await asked(NETWORK)).flush({ id: 60, name: 'Avisos Norte' });
    (await asked(MEMBERS)).flush(pageOf(LIST));
    await stable();

    expect(text()).toContain('Avisos Norte');
    expect(element().querySelector('[role=alert]')?.textContent).toContain('ya tiene una red');
  });

  it('explains to who does not sell how to have one', async () => {
    const { text, has, server } = await open(false);

    expect(text()).toContain('Tu empresa no le vende a otras.');
    expect(has('Ir a Mi cuenta')).toBe(true);
    server.expectNone(NETWORK);
  });

  it('invites a company by its CUIT, showing its name before', async () => {
    const { press, write, asked, text, stable } = await openNetwork();
    press('Invitar a la red');
    write('CUIT', '20-12345678-6');
    const search = await asked(COMPANIES);
    expect(paramsOf(search)).toEqual({ q: '20123456786' });
    search.flush(pageOf([PLAZA]));
    await stable();
    expect(text()).toContain('Encontramos: Kiosco La Plaza.');

    press('Mandar invitación');
    const request = await asked(MEMBERS, 'POST');
    expect(request.request.body).toEqual({ companyId: 5 });
    request.flush(null, CREATED);
    (await asked(MEMBERS)).flush(pageOf([...LIST, member(5, 'Kiosco La Plaza', 'INVITED')]));
    await stable();
    expect(text()).toContain('Invitaste a Kiosco La Plaza.');
  });

  it('does not ask for a CUIT that is wrong, nor invites who does not exist', async () => {
    const { press, write, asked, text, server, stable } = await openNetwork();
    press('Invitar a la red');
    write('CUIT', '20-12345678-1');
    press('Mandar invitación');
    await stable();
    expect(text()).toContain('El último número no coincide.');
    server.expectNone((request) => request.url === COMPANIES);

    write('CUIT', '20-12345678-6');
    (await asked(COMPANIES)).flush(pageOf([]));
    await stable();
    press('Mandar invitación');
    await stable();
    expect(text()).toContain('No encontramos ninguna empresa con ese CUIT.');
    server.expectNone({ url: MEMBERS, method: 'POST' });
  });

  it('does not choose between two companies', async () => {
    const { press, write, asked, text, server, stable } = await openNetwork();
    press('Invitar a la red');
    write('CUIT', '20-12345678-6');
    // Somebody can call their company with the number of another one.
    (await asked(COMPANIES)).flush(
      pageOf([{ ...PLAZA, id: 9, name: 'Kiosco 20123456786' }, PLAZA]),
    );
    await stable();
    press('Mandar invitación');
    await stable();

    expect(text()).toContain('Encontramos más de una empresa');
    server.expectNone({ url: MEMBERS, method: 'POST' });
  });

  it('says who is the supplier of the network', async () => {
    const { text } = await openNetwork();

    expect(text()).toContain('Proveedor de la red: Distribuidora Norte');
  });

  it('says that the company was already invited', async () => {
    const { press, write, asked, text, stable } = await openNetwork();
    press('Invitar a la red');
    write('CUIT', '20-12345678-6');
    (await asked(COMPANIES)).flush(pageOf([PLAZA]));
    await stable();
    press('Mandar invitación');
    (await asked(MEMBERS, 'POST')).flush({ code: 'ALREADY_INVITED' }, CONFLICT);

    // Another administrator did it: the list did not have it yet.
    (await asked(MEMBERS)).flush(pageOf([...LIST, member(5, 'Kiosco La Plaza', 'INVITED')]));
    await vi.waitFor(() => expect(text()).toContain('Ya invitaste a esa empresa.'));
    expect(text()).toContain('Invitado');
  });

  it('offers the way back when its page is left without anybody', async () => {
    const { text, has } = await openNetwork([], 20);

    expect(text()).not.toContain('Todavía no invitaste a nadie');
    expect(has('Ver la primera página')).toBe(true);
  });

  it('takes a member out, after saying what it changes', async () => {
    const { press, asked, text, stable } = await openNetwork();
    press('Sacar a Kiosco Don Pepe');
    expect(text()).toContain('Puede seguir pidiéndote.');
    press('Sacar de la red');
    const request = await asked(`${MEMBERS}/2`, 'DELETE');
    expect(paramsOf(request)).toEqual({ status: 'ACTIVE' });
    request.flush(null);
    (await asked(MEMBERS)).flush(pageOf([LIST[1]]));
    await stable();

    expect(text()).toContain('Kiosco Don Pepe ya no está en tu red.');
  });

  it('cancels an invitation, also when it was already gone', async () => {
    const { press, asked, text, stable } = await openNetwork();
    press('Cancelar la invitación de Almacén Rosa');
    press('Cancelar invitación');
    const request = await asked(`${MEMBERS}/3`, 'DELETE');
    expect(paramsOf(request)).toEqual({ status: 'INVITED' });
    request.flush({ code: 'NOT_FOUND' }, MISSING);
    (await asked(MEMBERS)).flush(pageOf([LIST[0]]));
    await stable();

    expect(text()).toContain('Almacén Rosa ya no está invitada a tu red.');
  });

  it('warns that it changed, and takes nobody out', async () => {
    const { press, asked, text, dialog, element, stable } = await openNetwork();
    press('Cancelar la invitación de Almacén Rosa');
    press('Cancelar invitación');
    // They accepted a moment before.
    (await asked(`${MEMBERS}/3`, 'DELETE')).flush({ code: 'INVALID_STATUS' }, CONFLICT);
    (await asked(MEMBERS)).flush(pageOf([LIST[0], member(3, 'Almacén Rosa', 'ACTIVE')]));
    await stable();

    expect(dialog()).toBeNull();
    const warning = element().querySelector('[role=alert]')!;
    expect(warning.textContent).toContain('Esto ya cambió de estado. Mirá cómo quedó.');
    expect(document.activeElement).toBe(warning.closest('app-banner'));
    expect(text()).not.toContain('ya no está');
    expect(text()).not.toContain('No sabemos si se hizo');
    expect(element().querySelector('[aria-label="Sacar a Almacén Rosa"]')).not.toBeNull();
  });

  it('says that the company cannot be invited any more', async () => {
    const { press, write, asked, text, dialog, stable } = await openNetwork();
    press('Invitar a la red');
    write('CUIT', '20-12345678-6');
    (await asked(COMPANIES)).flush(pageOf([PLAZA]));
    await stable();
    press('Mandar invitación');
    // Suspended between the search and the invitation.
    (await asked(MEMBERS, 'POST')).flush({ code: 'NOT_FOUND' }, MISSING);

    await vi.waitFor(() =>
      expect(dialog()!.textContent).toContain('Esa empresa ya no está disponible.'),
    );
    expect(text()).not.toContain('No lo encontramos.');
  });

  it('says that nobody knows when the answer of a cancel is lost, and shows how it is', async () => {
    const { press, asked, text, dialog, stable } = await openNetwork();
    press('Cancelar la invitación de Almacén Rosa');
    press('Cancelar invitación');
    (await asked(`${MEMBERS}/3`, 'DELETE')).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(dialog()!.textContent).toContain('No pudimos completar'));
    press('Volver');
    (await asked(MEMBERS)).flush(pageOf([LIST[0]]));
    await stable();

    expect(text()).toContain('No sabemos si se hizo. Mirá cómo quedó.');
    expect(text()).not.toContain('Invitado');
  });

  it('does not say that nothing was saved when a lost invitation finds the server busy', async () => {
    const { press, write, asked, dialog, stable } = await openNetwork();
    press('Invitar a la red');
    write('CUIT', '20-12345678-6');
    (await asked(COMPANIES)).flush(pageOf([PLAZA]));
    await stable();
    press('Mandar invitación');
    (await asked(MEMBERS, 'POST')).error(new ProgressEvent('error'));
    await vi.waitFor(() => expect(dialog()!.textContent).toContain('No pudimos completar'));

    press('Mandar invitación');
    (await asked(MEMBERS, 'POST')).flush(
      { code: 'BUSY' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    await vi.waitFor(() => expect(dialog()!.querySelector('[role=alert]')).not.toBeNull());

    // BUSY only speaks for this attempt: the first one may have been saved.
    expect(dialog()!.textContent).toContain('No pudimos completar la operación. Probá de nuevo.');
    expect(dialog()!.textContent).not.toContain('no se guardó nada');
  });
});

describe('My network with nothing', () => {
  it('shows the empty state, with the form, to who has none', async () => {
    const { asked, element, stable } = await open();
    (await asked(NETWORK)).flush({ code: 'NOT_FOUND' }, MISSING);
    await stable();

    expect(emptyStates(element())).toEqual([
      [
        'Todavía no tenés una red',
        'Las empresas que invites reciben un aviso cuando cambiás precios o tu catálogo. Nadie ve tu stock.',
        'Crear mi red',
      ],
    ]);
  });

  it.each([
    [
      0,
      [
        'Todavía no invitaste a nadie',
        'Usá «Invitar a la red» para sumar a quienes te compran.',
        '',
      ],
    ],
    [3, ['No queda nada en esta página', '', 'Ver la primera página']],
  ])('shows the empty state of the members, with %s in total', async (totalElements, state) => {
    const { element } = await openNetwork([], totalElements);

    expect(emptyStates(element())).toEqual([state]);
  });
});
