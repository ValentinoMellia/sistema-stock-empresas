import { emptyStates } from '../../testing/screen';
import { openScreen, pageOf, paramsOf } from '../../testing/screen';
import { Activity } from './activity';

const ROUTES = [{ path: 'activity', component: Activity }];
const ACTIVITY = '/api/v1/activity';
const DAY = 24 * 60 * 60 * 1000;
const done = (type: string, action: string, more: object) => ({
  ...{ id: 1, type, action, user: 'Nora Díaz', otherCompany: null, targetId: 61 },
  ...{ product: null, quantity: null, oldPrice: null, newPrice: null, reason: null },
  ...{ createdAt: '2026-01-10T12:00:00Z', ...more },
});
const LIST = [
  done('SHIPMENT', 'RECEIVED', {}),
  done('PURCHASE', 'ACCEPTED', { targetId: 128, user: 'Pedro', otherCompany: 'Kiosco Don Pepe' }),
  done('MOVEMENT', 'CORRECTION', {
    ...{ targetId: 10, product: 'Gaseosa cola', quantity: -2, reason: 'rotura' },
  }),
  done('PRICE', 'PRICE', { targetId: 10, product: 'Gaseosa cola', oldPrice: 1350, newPrice: 1500 }),
];
const TOTALS = { SHIPMENT: 14, PURCHASE: 22, MOVEMENT: 61, PRICE: 8 };

async function openActivity(address = '/activity', rows: object[] = LIST) {
  const screen = await openScreen(ROUTES, address, { role: 'SUPERVISOR' });
  /** The totals ask for one row of each type: all they need is how many there are. */
  const totals = async () => {
    const requests = await vi.waitFor(() => {
      const found = screen.server.match(
        ({ url, params }) => url === ACTIVITY && params.get('size') === '1',
      );
      expect(found).toHaveLength(4);
      return found;
    });
    requests.forEach((request) => {
      const type = request.request.params.get('type') as keyof typeof TOTALS;
      request.flush({ content: [], page: { ...pageOf([]).page, totalElements: TOTALS[type] } });
    });
    return requests.map(paramsOf);
  };
  const people = async () =>
    (await screen.asked('/api/v1/users')).flush(
      pageOf([
        { id: 3, name: 'Nora Díaz', active: true },
        { id: 4, name: 'Diego Paz', active: false },
      ]),
    );
  const list = (answer: object[] = rows) =>
    vi.waitFor(() => {
      const request = screen.server.expectOne(
        ({ url, params }) => url === ACTIVITY && !params.has('size'),
      );
      request.flush(pageOf(answer));
      return paramsOf(request);
    });
  return { ...screen, totals, people, list };
}

async function openAll(address?: string, rows?: object[]) {
  const screen = await openActivity(address, rows);
  const asked = await screen.totals();
  await screen.people();
  const params = await screen.list();
  await screen.stable();
  return { ...screen, params, asked };
}

const choose = (element: Element, label: string, value: string) => {
  const tag = [...element.querySelectorAll('label')].find((l) => l.textContent?.trim() === label)!;
  const select = element.querySelector<HTMLSelectElement>(`#${tag.htmlFor}`)!;
  select.value = value;
  select.dispatchEvent(new Event('change'));
};

describe('Activity', () => {
  it('says who did what, and where to see it', async () => {
    const { element } = await openAll();

    const rows = [...element().querySelectorAll('tbody tr')];
    const texts = rows.map((row) => row.textContent!.replace(/\s+/g, ' '));
    ['Nora Díaz', 'Envío', 'Recibió el envío 61'].forEach((part) =>
      expect(texts[0]).toContain(part),
    );
    expect(texts[1]).toContain('Aceptó el pedido 128');
    expect(texts[2]).toContain('Corrigió Gaseosa cola: -2 unidades «rotura»');
    expect(texts[3]).toContain('Gaseosa cola: $ 1.350 a $ 1.500');
    expect(rows.map((row) => row.querySelector('a')?.getAttribute('href'))).toEqual([
      ...['/shipments/61', '/purchases/128', '/stock/10', '/stock/10'],
    ]);
  });

  it('shows what the other company did as theirs, not as of somebody here', async () => {
    const { element } = await openAll();

    const row = element().querySelectorAll('tbody tr')[1].textContent;
    expect(row).toContain('Kiosco Don Pepe');
    expect(row).not.toContain('Pedro');
  });

  it.each([
    [done('PRICE', 'PRICE', { product: 'Yerba', newPrice: 900 }), 'Yerba: $\u00a0900'],
    [
      done('MOVEMENT', 'OUTBOUND', { product: 'Yerba', quantity: -24 }),
      'Restó stock de Yerba: 24 unidades',
    ],
    [done('SHIPMENT', 'SOMETHING_NEW', {}), 'Cambió el envío 61'],
  ])('puts it into words: %o', async (row, words) => {
    const { element } = await openAll('/activity', [row]);

    expect(element().querySelector('.title')?.textContent).toBe(words);
  });

  it('shows the last seven days, whole', async () => {
    const { params, box } = await openAll();

    const from = new Date(params['from']!);
    const to = new Date(params['to']!);
    expect(from.getHours() + from.getMinutes()).toBe(0);
    expect(Math.round((to.getTime() - from.getTime()) / DAY)).toBe(7);
    expect(to.getTime()).toBeGreaterThan(Date.now());
    expect(box('Desde').value).toMatch(/^\d{4}-\d{2}-\d{2}$/);
  });

  it('counts each type with the same person and dates', async () => {
    const { element, asked, params } = await openAll('/activity?userId=3&type=PRICE&page=2');

    expect(params).toMatchObject({ userId: '3', type: 'PRICE', page: '1' });
    asked.forEach((one) => {
      expect(one).toMatchObject({ userId: '3', from: params['from'], to: params['to'] });
    });
    const tiles = [...element().querySelectorAll('.totals a')];
    expect(tiles.map((a) => a.textContent!.replace(/\s+/g, ' ').trim())).toEqual([
      ...['Envíos 14', 'Pedidos 22', 'Movimientos de stock 61', 'Cambios de precio 8'],
    ]);
    expect(tiles.map((a) => a.getAttribute('aria-current'))).toEqual([null, null, null, 'true']);
  });

  it('filters by a type without counting again', async () => {
    const { press, list, router, server } = await openAll('/activity?page=2');
    press('Movimientos de stock 61');

    expect(await list()).toMatchObject({ type: 'MOVEMENT', page: '0' });
    expect(router.url).toBe('/activity?type=MOVEMENT');
    server.verify();
  });

  it('filters by person, also by who does not work here any more', async () => {
    const { element, list, totals } = await openAll();
    choose(element(), 'Persona', '4');

    expect(await list()).toMatchObject({ userId: '4' });
    expect(await totals()).toHaveLength(4);
  });

  it.each([
    ['2026-03-10', '2026-03-01', '«Desde» tiene que ser anterior a «Hasta».'],
    ['2026-01-01', '2026-04-01', 'Elegí como mucho 90 días.'],
  ])('does not ask for what the server refuses: %s to %s', async (from, to, message) => {
    const { text, people, server } = await openActivity(`/activity?from=${from}&to=${to}`);
    await people();

    await vi.waitFor(() => expect(text()).toContain(message));
    server.expectNone((request) => request.url === ACTIVITY);
  });

  it('accepts exactly 90 days', async () => {
    const { params } = await openAll('/activity?from=2026-01-01&to=2026-03-31');

    expect(new Date(params['to']!).getDate()).toBe(31);
  });

  it('waits until the date is whole', async () => {
    const { write, box, text, stable, router, server } = await openAll(
      '/activity?from=2026-01-01&to=2026-01-05',
    );
    write('Desde', '');
    await vi.waitFor(() => expect(text()).toContain('Elegí las dos fechas.'));
    expect(box('Desde').getAttribute('aria-invalid')).toBe('true');
    await stable();
    server.verify();

    write('Desde', '2026-01-03');
    await vi.waitFor(() => expect(router.url).toContain('from=2026-01-03'));
  });

  it('marks the date that is missing, not the other one', async () => {
    const { write, box } = await openAll('/activity?from=2026-01-01&to=2026-01-05');
    write('Hasta', '');

    await vi.waitFor(() => expect(box('Hasta').getAttribute('aria-invalid')).toBe('true'));
    expect(box('Desde').getAttribute('aria-invalid')).toBeNull();
  });

  it('asks once for a date typed quickly, and for its first page', async () => {
    const { write, list, totals, stable, server } = await openAll(
      '/activity?from=2026-01-01&to=2026-01-20&page=2',
    );
    ['2026-01-01', '2026-01-10', '2026-01-15'].forEach((day) => write('Desde', day));
    write('Hasta', '2026-01-18');

    const params = await list();
    expect(params['page']).toBe('0');
    expect(new Date(params['from']!).getDate()).toBe(15);
    expect(new Date(params['to']!).getDate()).toBe(18);
    await totals();
    await stable();
    server.verify();
  });

  const MEMBERS = Array.from({ length: 230 }, (_, i) => ({ id: i + 1, name: `Persona ${i + 1}` }));
  const pageOfMembers = (number: number, total: number) => ({
    content: MEMBERS.slice(0, total).slice(number * 100, (number + 1) * 100),
    page: { number, size: 100, totalElements: total, totalPages: Math.ceil(total / 100) },
  });
  const peopleOffered = (element: Element) =>
    [...element.querySelector('select')!.options].map((option) => option.textContent!.trim());

  it('offers everybody in a company with more than 100 people', async () => {
    const { server, asked, totals, list, element, stable } = await openActivity();
    await totals();
    await list();
    const first = await asked('/api/v1/users');
    expect(paramsOf(first)).toEqual({ size: '100' });
    first.flush(pageOfMembers(0, 230));
    const rest = await vi.waitFor(() => {
      const found = server.match(({ url }) => url === '/api/v1/users');
      expect(found).toHaveLength(2);
      return found;
    });
    expect(rest.map(paramsOf)).toEqual([
      { page: '1', size: '100' },
      { page: '2', size: '100' },
    ]);
    // The last one answers first, and the order is kept.
    rest[1].flush(pageOfMembers(2, 230));
    rest[0].flush(pageOfMembers(1, 230));
    await stable();

    expect(peopleOffered(element())).toEqual(['Todas', ...MEMBERS.map(({ name }) => name)]);
    server.verify();
  });

  it('offers once who came in two pages, because somebody joined in between', async () => {
    const { asked, totals, list, element, stable } = await openActivity();
    await totals();
    await list();
    (await asked('/api/v1/users')).flush(pageOfMembers(0, 130));
    const moved = pageOfMembers(1, 130);
    (await asked('/api/v1/users')).flush({ ...moved, content: [MEMBERS[99], ...moved.content] });
    await stable();

    expect(peopleOffered(element())).toEqual([
      'Todas',
      ...MEMBERS.slice(0, 130).map(({ name }) => name),
    ]);
  });

  it('asks only once for up to 100 people', async () => {
    const { server, asked, totals, list, element, stable } = await openActivity();
    await totals();
    await list();
    (await asked('/api/v1/users')).flush(pageOfMembers(0, 100));
    await stable();

    expect(peopleOffered(element())).toHaveLength(101);
    server.verify();
  });

  it('says that the people are missing if one of their pages fails', async () => {
    const { server, asked, totals, list, element, press, text, stable } = await openActivity();
    await totals();
    await list();
    (await asked('/api/v1/users')).flush(pageOfMembers(0, 130));
    (await asked('/api/v1/users')).flush(null, { status: 500, statusText: 'Server Error' });
    await stable();
    expect(text()).toContain('No pudimos traer las personas');
    expect(peopleOffered(element())).toEqual(['Todas']);

    press('Probar de nuevo');
    (await asked('/api/v1/users')).flush(pageOfMembers(0, 130));
    (await asked('/api/v1/users')).flush(pageOfMembers(1, 130));
    await stable();
    expect(text()).not.toContain('No pudimos');
    expect(peopleOffered(element())).toHaveLength(131);
    server.verify();
  });

  it('says so when the person of the address is not in the list', async () => {
    const { element } = await openAll('/activity?userId=999');

    const chosen = element().querySelector('select')!.selectedOptions[0];
    expect(chosen.textContent).toContain('Persona no encontrada');
  });

  it('forgets an address that makes no sense', async () => {
    const { params } = await openAll('/activity?from=ayer&to=2026-99-99&type=ALL&userId=x');

    expect(params['type']).toBeUndefined();
    expect(params['userId']).toBeUndefined();
    expect(new Date(params['to']!).getTime()).toBeGreaterThan(Date.now());
  });

  it('offers to clear the filters when there is nothing', async () => {
    const { text, has } = await openAll('/activity?type=PRICE', []);

    expect(text()).toContain('No encontramos nada con esos filtros');
    expect(has('Limpiar filtros')).toBe(true);
  });

  it('still shows the list if the totals or the people fail', async () => {
    const { server, asked, list, totals, people, press, text, stable } = await openActivity();
    const broken = { status: 500, statusText: 'Server Error' };
    (await asked('/api/v1/users')).flush(null, broken);
    server
      .match(({ url, params }) => url === ACTIVITY && params.has('size'))
      .forEach((request) => request.flush(null, broken));
    await list();
    await stable();

    expect(text()).toContain('Recibió el envío 61');
    expect(text()).toContain('No pudimos traer las personas');

    press('Probar de nuevo');
    await totals();
    await people();
    await stable();
    expect(text()).toContain('Envíos 14');
    expect(text()).not.toContain('No pudimos');
    server.verify();
  });
});

describe('An activity with nothing', () => {
  it.each([
    [
      '/activity',
      'Nadie hizo nada en los últimos 7 días',
      'Acá vas a ver qué hizo tu equipo y qué pasó con tus pedidos y envíos.',
      '',
    ],
    ['/activity?type=PRICE', 'No encontramos nada con esos filtros', '', 'Limpiar filtros'],
  ])('shows the empty state in %s', async (address, heading, explanation, action) => {
    const { element } = await openAll(address, []);

    expect(emptyStates(element())).toEqual([[heading, explanation, action]]);
  });
});
