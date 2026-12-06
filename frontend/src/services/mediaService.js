import axios from 'axios';
import { API_BASE } from './config';

const MEDIA_URL = `${API_BASE}/media`;

const mediaService = {
    // purpose: 'CAMPAIGN_IMAGE' (a public picture), 'KYC_DOCUMENT' or 'CAMPAIGN_DOCUMENT'
    // (private: only the owner and administrators can open them).
    uploadFile: async (file, purpose = 'CAMPAIGN_IMAGE') => {
        const formData = new FormData();
        formData.append('file', file);

        const response = await axios.post(`${MEDIA_URL}/upload`, formData, {
            params: { purpose },
            headers: {
                'Content-Type': 'multipart/form-data',
            },
        });
        return response.data; // { id, url, ... }
    },

    // Private documents have no address that can simply be opened. The API hands out a link
    // that works for a few minutes, to the owner or an administrator, and records it.
    // The tab is opened first, while the click is still being handled, so the browser does
    // not block it as a pop-up.
    openDocument: async (documentUrl) => {
        const tab = window.open('', '_blank');
        try {
            const fileId = String(documentUrl).split('?')[0].split('/').pop();
            const response = await axios.get(`${MEDIA_URL}/documents/${fileId}`);
            if (tab) {
                tab.opener = null;
                tab.location.href = response.data.url;
            } else {
                window.location.assign(response.data.url);
            }
        } catch (error) {
            if (tab) tab.close();
            throw error;
        }
    }
};

export default mediaService;
