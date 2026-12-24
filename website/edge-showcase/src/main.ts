import './styles/base.css';
import './styles/chrome.css';
import './styles/notebook.css';
import './styles/stages.css';
import './styles/gemma.css';

import { LoomaEdgeApp } from './app';

const mountEl = document.getElementById('app');
if (mountEl) {
  const app = new LoomaEdgeApp(mountEl);
  app.mount();
}
