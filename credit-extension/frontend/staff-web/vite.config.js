import {defineConfig} from 'vite';
export default defineConfig({server:{host:'127.0.0.1',port:15173,strictPort:true,proxy:{'/api/credit':{target:'http://127.0.0.1:18080',changeOrigin:false}}},preview:{host:'127.0.0.1',port:15173,strictPort:true}});
