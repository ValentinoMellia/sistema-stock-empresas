/** Simple strokes on a 24 x 24 board. */
export const ICONS = {
  tasks: 'M3 6l2 2 4-4M13 6h8M3 12l2 2 4-4M13 12h8M3 18l2 2 4-4M13 18h8',
  stock: 'M12 3l8 4.5v9L12 21l-8-4.5v-9zM4 7.5l8 4.5 8-4.5M12 12v9',
  orders: 'M8 4H5v17h14V4h-3M9 2.5h6v3.5H9zM8.5 11h7M8.5 15h7',
  shipments:
    'M2 6h12v11H2zM14 10h4l4 4v3h-8M6.5 20a2 2 0 100-4 2 2 0 000 4M17.5 20a2 2 0 100-4 2 2 0 000 4',
  companies: 'M4 10v11h16V10M2.5 10L5 3h14l2.5 7zM9 21v-6h6v6',
  news: 'M6 16V11a6 6 0 0112 0v5l2 2H4zM10 21h4',
  activity: 'M2 12h5l3-8 4 16 3-8h5',
  company: 'M5 21V3h14v18M3 21h18M9 7h2M13 7h2M9 11h2M13 11h2M10 21v-5h4v5',
  more: 'M4 6h16M4 12h16M4 18h16',
  search: 'M11 18a7 7 0 100-14 7 7 0 000 14M16 16l5 5',
  person: 'M12 12a4 4 0 100-8 4 4 0 000 8M4 21c0-4 3.5-6 8-6s8 2 8 6',
  alert: 'M12 3L2 20h20zM12 9v5M12 16.5v1',
  check: 'M4 12.5l5 5L20 6.5',
  next: 'M9 5l7 7-7 7',
  prev: 'M15 5l-7 7 7 7',
  down: 'M5 9l7 7 7-7',
  radioOn: 'M12 21a9 9 0 100-18 9 9 0 000 18M12 15a3 3 0 100-6 3 3 0 000 6M12 13v-2',
  radioOff: 'M12 21a9 9 0 100-18 9 9 0 000 18',
  info: 'M12 21a9 9 0 100-18 9 9 0 000 18M12 11v5M12 7.5v.5',
  boxOff: 'M4 4h16v16H4z',
  boxOn: 'M4 4h16v16H4zM7.5 12.5l3 3 6-7',
} as const;

export type IconName = keyof typeof ICONS;
