import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { BrowserRouter } from 'react-router';
import { VisitorSession } from './VisitorSession.jsx';
import App from './App.jsx';
import './styles.css';

createRoot(document.getElementById('root')).render(
  <StrictMode>
    <BrowserRouter>
      <VisitorSession><App /></VisitorSession>
    </BrowserRouter>
  </StrictMode>,
);
