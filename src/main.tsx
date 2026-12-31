import {createRoot} from 'react-dom/client';
import App from './App.tsx';
import './index.css';

try {
  const saved = localStorage.getItem('kairo-theme');
  const root = document.documentElement;
  if (saved === 'light') {
    root.classList.remove('dark');
  } else {
    root.classList.add('dark');
  }
} catch {
  document.documentElement.classList.add('dark');
}

createRoot(document.getElementById('root')!).render(<App />);
