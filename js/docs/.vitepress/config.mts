import { existsSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { defineConfig } from 'vitepress';

// The API reference's sidebar, written by TypeDoc (npm run docs:api).
const sidebarFile = fileURLToPath(new URL('../api/typedoc-sidebar.json', import.meta.url));
const apiSidebar = existsSync(sidebarFile) ? JSON.parse(readFileSync(sidebarFile, 'utf8')) : [];

const guide = [
  {
    text: 'Introduction',
    items: [
      { text: 'What this is', link: '/guide/' },
      { text: 'Getting started', link: '/guide/getting-started' },
    ],
  },
  {
    text: 'Playing games',
    items: [
      { text: 'Starting games', link: '/guide/games' },
      { text: 'Playing a seat', link: '/guide/seats' },
      { text: 'Answering questions', link: '/guide/questions' },
    ],
  },
  {
    text: 'Cards and decks',
    items: [
      { text: 'Cards and decks', link: '/guide/cards-and-decks' },
      { text: "Forge's settings", link: '/guide/settings' },
    ],
  },
  {
    text: "Forge's modes",
    items: [
      { text: 'The player seat', link: '/guide/modes' },
      { text: 'Sealed, puzzles, gauntlets', link: '/guide/single-player' },
      { text: 'Limited events and drafts', link: '/guide/limited' },
      { text: 'Quest', link: '/guide/quest' },
      { text: 'Planar Conquest', link: '/guide/conquest' },
      { text: 'Boosters and card pictures', link: '/guide/boosters-and-pictures' },
      { text: 'Adventure', link: '/guide/adventure' },
      { text: 'Players and your own server', link: '/guide/players-and-servers' },
    ],
  },
  {
    text: 'Reference',
    items: [
      { text: 'Events', link: '/guide/events' },
      { text: 'Errors', link: '/guide/errors' },
      { text: 'API reference', link: '/api/' },
    ],
  },
];

export default defineConfig({
  title: 'forge-adapter-client',
  description: 'Play Forge, the Magic: The Gathering rules engine, from JavaScript and TypeScript.',
  cleanUrls: true,
  themeConfig: {
    nav: [
      { text: 'Guide', link: '/guide/' },
      { text: 'API reference', link: '/api/' },
    ],
    sidebar: {
      '/guide/': guide,
      '/api/': [{ text: 'API reference', link: '/api/' }, ...apiSidebar],
    },
    search: { provider: 'local' },
    outline: { level: [2, 3] },
  },
});
