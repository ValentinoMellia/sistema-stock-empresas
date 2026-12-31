import { Role } from '../core/session';
import { emptyStates } from '../../testing/screen';
import { CONFLICT, openScreen, pageOf, paramsOf } from '../../testing/screen';
import { MyNetworks } from './my-networks';
import { News } from './news';

const ROUTES = [
  { path: 'news', component: News },
  { path: 'news/networks', component: MyNetworks },
];
const NEWS = '/api/v1/news';
const MEMBERSHIPS = '/api/v1/memberships';
const change = (id: number, type: string, more: object) => ({
  ...{ id, type, product: `Producto ${id}`, company: 'Distribuidora Norte' },
  ...{ oldPrice: null, newPrice: null, isNew: false, createdAt: '2026-01-10T12:00:00Z' },
  ...more,
});
const LIST = [
  change(9, 'PRICE', { oldPrice: 1500, newPrice: 1650, isNew: true }),
  change(8, 'PUBLISHED', { newPrice: 250 }),
  change(7, 'WITHDRAWN', { oldPrice: 1090 }),
];
const INVITATION = {
  ...{ networkId: 60, network: 'Avisos del valle', company: 'Fábrica del Valle' },
  ...{ status: 'INVITED', since: null },
};
const NORTH = {
  ...{ networkId: 61, network: 'Avisos Norte', company: 'Distribuidora Norte' },
  ...{ status: 'ACTIVE', since: '2026-01-10T12:00:00Z' },
};

async function openNews(
  role: Role = 'OPERATOR',
  news: object[] = LIST,
  address = '/news',
  totalElements = news.length,
) {
  const screen = await openScreen(ROUTES, address, { role });
  const { content, page } = pageOf(news);
  (await screen.asked(NEWS)).flush({ content, page: { ...page, totalElements } });
  if (role === 'ADMIN') {
    const request = await screen.asked(MEMBERSHIPS);
    expect(paramsOf(request)).toEqual({ status: 'INVITED' });
    request.flush(pageOf([INVITATION]));
  }
  await screen.stable();
  return screen;
}

describe('News', () => {
  it('says what changed, and which ones are new', async () => {
    const { element, server } = await openNews();

    const rows = [...element().querySelectorAll('tbody tr')].map((row) =>
      row.textContent!.replace(/\s+/g, ' '),
    );
    expect(rows.map((row) => row.includes('Nueva'))).toEqual([true, false, false]);
    ['Precio', '$ 1.500', '$ 1.650'].forEach((part) => expect(rows[0]).toContain(part));
    expect(rows[1]).toContain('Producto nuevo');
    expect(rows[2]).toContain('Ya no se ofrece');
    // Only an administrator answers for the company.
    server.expectNone((request) => request.url === MEMBERSHIPS);
  });

  it('marks them as seen up to the newest one', async () => {
    const { press, asked, has, stable } = await openNews();
    press('Marcar como vistas');
    const request = await asked(`${NEWS}/seen`, 'PUT');
    expect(request.request.body).toEqual({ lastSeenId: 9 });
    request.flush(null);
    (await asked(NEWS)).flush(pageOf(LIST.map((one) => ({ ...one, isNew: false }))));
    await stable();

    expect(has('Marcar como vistas')).toBe(false);
  });

  it('does not offer it in another page: the newest ones are not there', async () => {
    const { has } = await openNews('OPERATOR', LIST, '/news?page=2');

    expect(has('Marcar como vistas')).toBe(false);
  });

  it('offers the way back from a page that is not there any more', async () => {
    const { text, has } = await openNews('OPERATOR', [], '/news?page=9', 3);

    expect(text()).not.toContain('Todavía no hay novedades');
    expect(has('Ver la primera página')).toBe(true);
  });

  it('explains where the news come from', async () => {
    const { text, has } = await openNews('OPERATOR', []);

    expect(text()).toContain('Todavía no hay novedades');
    expect(has('Mis redes')).toBe(false);
  });

  it.each([
    ['Aceptar', 'accept', 'Ya estás en la red de Fábrica del Valle.'],
    ['Rechazar', 'reject', 'Rechazaste la invitación de Fábrica del Valle.'],
  ])('lets the administrator answer an invitation: %s', async (button, end, notice) => {
    const { press, asked, text, stable, server } = await openNews('ADMIN');
    press(`${button} la invitación de Fábrica del Valle`);
    press(`${button} la invitación de Fábrica del Valle`);
    (await asked(`${MEMBERSHIPS}/60/${end}`, 'POST')).flush({});
    (await asked(MEMBERSHIPS)).flush(pageOf([]));
    (await asked(NEWS)).flush(pageOf(LIST));
    await stable();

    expect(text()).toContain(notice);
    server.verify();
  });

  it('shows how it is now when somebody else answered first', async () => {
    const { press, asked, element, text, stable } = await openNews('ADMIN');
    press('Aceptar la invitación de Fábrica del Valle');
    const request = await asked(`${MEMBERSHIPS}/60/accept`, 'POST');
    request.flush({ code: 'INVALID_STATUS' }, CONFLICT);
    (await asked(MEMBERSHIPS)).flush(pageOf([]));
    (await asked(NEWS)).flush(pageOf(LIST));
    await stable();

    expect(element().querySelector('[role=alert]')?.textContent).toContain('Mirá cómo quedó');
    expect(text()).not.toContain('Fábrica del Valle te invitó');
  });
});

describe('News when the invitation was cancelled', () => {
  it.each([
    ['Aceptar', 'accept'],
    ['Rechazar', 'reject'],
  ])('says it is not there any more, and takes it away: %s', async (button, end) => {
    const { press, asked, element, text, stable } = await openNews('ADMIN');
    press(`${button} la invitación de Fábrica del Valle`);
    const request = await asked(`${MEMBERSHIPS}/60/${end}`, 'POST');
    request.flush({ code: 'NOT_FOUND' }, { status: 404, statusText: 'Not Found' });
    (await asked(MEMBERSHIPS)).flush(pageOf([]));
    (await asked(NEWS)).flush(pageOf(LIST));
    await stable();

    const warning = element().querySelector('[role=alert]')!;
    expect(warning.textContent).toContain('Esa invitación ya no está disponible.');
    expect(text()).not.toContain('No lo encontramos.');
    expect(text()).not.toContain('Fábrica del Valle te invitó');
  });
});

describe('News when the answer is lost', () => {
  it('says that nobody knows, and shows how it is now', async () => {
    const { press, asked, text, stable } = await openNews('ADMIN');
    press('Aceptar la invitación de Fábrica del Valle');
    (await asked(`${MEMBERSHIPS}/60/accept`, 'POST')).error(new ProgressEvent('error'));
    (await asked(MEMBERSHIPS)).flush(pageOf([]));
    (await asked(NEWS)).flush(pageOf(LIST));
    await stable();

    expect(text()).toContain('No sabemos si se hizo. Mirá cómo quedó.');
    expect(text()).not.toContain('Probá de nuevo');
  });
});

describe('MyNetworks', () => {
  async function openNetworks() {
    const screen = await openScreen(ROUTES, '/news/networks', { role: 'ADMIN' });
    const request = await screen.asked(MEMBERSHIPS);
    expect(paramsOf(request)).toEqual({ status: 'ACTIVE', page: '0' });
    request.flush(pageOf([NORTH]));
    await screen.stable();
    return screen;
  }

  it('shows how it is now when the supplier took them out first', async () => {
    const { press, asked, text, dialog, stable } = await openNetworks();
    press('Salir de la red de Distribuidora Norte');
    press('Salir de la red');
    const gone = { status: 404, statusText: 'Not Found' };
    (await asked(`${MEMBERSHIPS}/61/leave`, 'POST')).flush({ code: 'NOT_FOUND' }, gone);
    (await asked(MEMBERSHIPS)).flush(pageOf([]));
    await stable();

    expect(dialog()).toBeNull();
    expect(text()).toContain('Ya no estás en la red de Distribuidora Norte.');
  });

  it('leaves a network, after saying what is lost', async () => {
    const { press, asked, text, server, stable } = await openNetworks();
    press('Salir de la red de Distribuidora Norte');
    expect(text()).toContain('Podés seguir pidiéndole.');
    server.expectNone(`${MEMBERSHIPS}/61/leave`);
    press('Salir de la red');
    (await asked(`${MEMBERSHIPS}/61/leave`, 'POST')).flush({});
    (await asked(MEMBERSHIPS)).flush(pageOf([]));
    await stable();

    expect(text()).toContain('Ya no estás en la red de Distribuidora Norte.');
    expect(text()).toContain('No estás en ninguna red');
  });
});

describe('News and networks with nothing', () => {
  const PAST = ['No queda nada en esta página', '', 'Ver la primera página'];

  it('shows the empty state of the news', async () => {
    const { element } = await openNews('OPERATOR', []);

    expect(emptyStates(element())).toEqual([
      [
        'Todavía no hay novedades',
        'Cuando estés en la red de un proveedor, sus cambios de precio y de catálogo aparecen acá.',
        '',
      ],
    ]);
  });

  it('shows the empty state of a page of news that is not there any more', async () => {
    const { element } = await openNews('OPERATOR', [], '/news?page=9', 3);

    expect(emptyStates(element())).toEqual([PAST]);
  });

  it.each([
    [
      0,
      [
        'No estás en ninguna red',
        'Sirven para enterarte de los cambios de tus proveedores. Las invitaciones llegan a Novedades.',
        '',
      ],
    ],
    [3, PAST],
  ])('shows the empty state of the networks, with %s in total', async (totalElements, state) => {
    const { asked, element, stable } = await openScreen(ROUTES, '/news/networks', {
      role: 'ADMIN',
    });
    const { content, page } = pageOf([]);
    (await asked(MEMBERSHIPS)).flush({ content, page: { ...page, totalElements } });
    await stable();

    expect(emptyStates(element())).toEqual([state]);
  });
});
