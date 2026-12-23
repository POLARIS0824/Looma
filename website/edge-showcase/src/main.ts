import './styles/base.css';
import './styles/chrome.css';
import './styles/hero.css';
import './styles/why.css';
import './styles/apps-index.css';
import './styles/chapters.css';
import './styles/gallery.css';
import './styles/craft.css';
import './styles/agent.css';
import './styles/weave.css';
import './styles/gemma.css';
import './styles/evolution.css';
import './styles/get.css';
import './styles/faq.css';
import './styles/footer.css';
import './styles/responsive.css';

import { LoomaEdgeApp } from './app';

const mountEl = document.getElementById('app');
if (mountEl) {
  const app = new LoomaEdgeApp(mountEl);
  app.mount();
}
