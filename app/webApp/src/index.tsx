import React from 'react';
import ReactDOM from 'react-dom/client';
import {AuthApp} from './AuthApp.tsx';

const rootElement = document.getElementById('root');
if (!rootElement) throw new Error('Failed to find the root element');

ReactDOM.createRoot(rootElement).render(
    <React.StrictMode>
        <AuthApp/>
    </React.StrictMode>
);
