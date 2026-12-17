import { Routes } from '@angular/router';

export const routes: Routes = [
  {
    path: '',
    loadComponent: () =>
      import('./pages/home/home-page.component').then((m) => m.HomePageComponent),
    title: 'Looma — Local-First Markdown Notes with On-Device Semantic Search',
  },
  {
    path: 'playground',
    loadComponent: () =>
      import('./pages/playground/playground-page.component').then((m) => m.PlaygroundPageComponent),
    title: 'Looma Playground — On-Device Search & Markdown Simulator',
  },
  {
    path: 'architecture',
    loadComponent: () =>
      import('./pages/architecture/architecture-page.component').then((m) => m.ArchitecturePageComponent),
    title: 'Looma Architecture — Safe Writes, Modules & FAQ',
  },
  {
    path: 'releases',
    loadComponent: () =>
      import('./pages/releases/releases-page.component').then((m) => m.ReleasesPageComponent),
    title: 'Looma v0.4.0 — Releases & Build From Source',
  },
  {
    path: '**',
    redirectTo: '',
  },
];
