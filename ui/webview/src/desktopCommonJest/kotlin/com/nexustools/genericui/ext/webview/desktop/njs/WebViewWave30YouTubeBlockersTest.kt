package com.nexustools.genericui.ext.webview.desktop.njs

import com.nexustools.genericui.ext.webview.desktop.cache.WebViewDiskNjsCompilationCache
import com.nexustools.genericui.ext.webview.desktop.engine.WebViewKNodeBootstrap
import com.nexustools.genericui.ext.webview.desktop.ipc.WebViewResolvedCapabilities
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

private fun createWave30Runtime(
    jsErrors: MutableList<String> = ArrayList(),
    consoleLogs: MutableList<String> = ArrayList()
): WebViewWorkerRuntime {
    WebViewKNodeBootstrap.ensureDefaultModulesRegistered()
    return WebViewWorkerRuntime(
        initialWidth = 640,
        initialHeight = 480,
        enableJavaScript = true,
        allowFileAccess = false,
        capabilities = WebViewResolvedCapabilities(),
        userAgentOverride = null,
        onConsoleMessage = { lvl, msg, _, _ -> consoleLogs.add("$lvl:$msg") },
        onJavaScriptError = { err -> jsErrors.add(err) },
        onPageFinished = { _, _, _ -> },
        onWebMessageToHost = {},
        onHostBridgeCall = { _, _ -> "{}" },
        njsCompilationCache = WebViewDiskNjsCompilationCache(enableDiskPersistence = false)
    )
}

@JestSuite
val webViewWave30YouTubeBlockersSuite: JestSuiteNode =
    jestSuite("WebViewWave30YouTubeBlockersTest") {

        it("arraySpliceZeroArgAndUndefinedDeleteCountFollowEcma262", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave30Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        var a1 = [1, 2, 3];
                        var r1 = a1.splice();
                        var a2 = [1, 2, 3];
                        var r2 = a2.splice(1, undefined);
                        var a3 = [1, 2, 3, 4];
                        var r3 = a3.splice(-2);
                        var a4 = [1, 2, 3];
                        var r4 = a4.splice(0, 1, 99);
                        window.__w30Splice = JSON.stringify({
                          r1: r1, a1: a1,
                          r2: r2, a2: a2,
                          r3: r3, a3: a3,
                          r4: r4, a4: a4
                        });
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave30.test/splice.html")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                val out = runtime.evaluateJavaScript("window.__w30Splice").second
                expect(out).toBe(
                    """{"r1":[],"a1":[1,2,3],"r2":[],"a2":[1,2,3],"r3":[3,4],"a3":[1,2],"r4":[1],"a4":[99,2,3]}"""
                )
            } finally {
                runtime.dispose()
            }
        }

        it("selfContainedZgVmComputesTransformedNChallengeWithoutErrors", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave30Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        window.__zgErr = "";
                        window.__lbaErr = "";
                        window.__acErr = "";
                        var g = {};
                        var eKa = 1;
                        var w = "call;url;C;A;length;j;D;;/;r;redirector.googlevideo.com;1969-12-31T17:16:20.000-06:45;scheme;/videoplayback;slice;splice;1969-12-31T17:01:14.000-07:00;match;push;1970-01-01T06:59:51.000+07:00;mn;fromCharCode;startsWith;path;toString;indexOf;split;forEach;get;1;reverse;fallback_count;NS;local;pop;B;https://local;n;s;=;/initplayback;sp;set;RF;cmo=td;1969-12-31T13:01:28.000-11:00;file;join;undefined;X_;fvip;index.m3u8;www.youtube.com;g4;1970-01-01T09:15:41.000+09:15;/api/manifest;lf;clone;&;rr;//;1969-12-31T20:30:29.000-03:30;a1.googlevideo.com;\\.googlevideo\\.com${'$'};true;unshift;assign;Untrusted URL;\\.a1\\.googlevideo\\.com${'$'};cmo;cW;1970-01-01T02:00:03.000+02:00;now;://;cmo=pf;signatureCipher;%3D;playerfallback;youtube.player.web_20261130_11_RC00;,;http://local;replace;rr?[1-9].*\\.c\\.youtube\\.com${'$'};WzHwGC1Uh7Ms6IBzN3-_w8_;OJ;/file/index.m3u8".split(";");
                        var zG=function(a,b,c){var d=b^a;if((a+2^8)<a&&(a-8^13)>=a)a:{var e=c[w[d^5084]](w[d^5057]),f=[-(d^883784775),d^2095829099,d^1958854510,d^1910240728,-(d^2053676132),-(d^696908891),uma,aKa,-(d^859153903),d^237829995,w[d^5006],null,d^2106507866,d^1283433245,e,Dea,d^1520704393,d^361401826,-(d^1103032134),d^1148450436,Mba,d^1839177182,d^1910240728,-(d^1756501130),d^321765538,VIa,${'$'}Ha,d^1153757703,-(d^1994044411),-(d^495720405),-(d^241365814),null,d^562050142,d^490978130,d^1839177182,d^24938011,d^1635716087,
                        Saa,-(d^1845088386),d^361401826,bKa,d^1679284119,d^1987982986,-(d^535386306),d^2100824754,e,-(d^1895667746),-(d^1541073107),d^560243460,-(d^1720112576),-(d^201618970),-(d^467445899),d^2120265619,kua,d^773919437,d^1260038446,cKa,-(d^1809956457),d^238062378,FEa,-(d^241365814),d^1537861269,-(d^1414478300),d^2116727862,-(d^1599758134),PBa,d^1521121548,-(d^184225440),ila,d^243455487,/();[/,-88,/,]{/,e,-(d^477882386),d^234708090,d^129222317,dKa,-(d^1565115818),-(d^1184355094),d^1363807724,-(d^722159917),
                        -(d^1875120552),/()'[,](({()\/){)}[}]/,d^789419951,-(d^549274160),null,d^129222317,d^2088574586,ala,d^814014302,-(d^1901619858)];f[d^5069]=f;f[d^5081]=f;f[d^5010]=f;if(typeof eKa===w[d^5110]){var h=c;break a}try{try{var k=Lba(6,d^2737,f,Date)}catch(l){window.__lbaErr=String(l)+(l&&l.stack?' '+l.stack:'');k=yi(d^5077,d^2114,f)}try{k=ac(d^5078,d^8115,f,Date)}catch(l){window.__acErr=String(l)+(l&&l.stack?' '+l.stack:'');(0,f[1])(f[d^5113],f[(d^5064)-0*(d^5057)**(new Date(w[d^4993])/(d^4142))]),(((0,f[d^5013])(f[d^5110],f[d^5107]),f[d^5115])(f[d^5064]),f[d^5006])(f[d^5107],f[d^5103])}}catch(l){window.__zgErr=String(l)+(l&&l.stack?' '+l.stack:'');h=w[d^5013]+c;break a}h=e[w[d^5097]](w[d^5057])}(a&113)==a&&(xi(d^2261,d^6532,c),e=nh(d^2253,d^6877,c[w[d^2246]](w[d^2254])||w[d^2269])[w[d^2240]](w[d^2197]),h=c[w[d^2253]]===w[d^2263]&&e[w[4]]>1&&!!e[1]);return h};
                        var Lba=function(a,b,c,d){var e=b^a;if((a&58)==a){for(var f=e^7836,h=[];++f-h[w[4]]-(e^7932);){switch(f){case e^7910:f-=e^7890;case e^7815:case e^7808:case e^7809:continue;case e^7847:f=e^7923;case e^7810:case e^7811:case e^7868:continue;case e^7922:f=e^7811}h[w[e^7886]](String[w[e^7881]](f))}var k=h}a-6&3||(c[e^6521]<=5&&((0,c[e^6474])((0,c[6])(c[e^6494],c[e^6510]),c[e^6526],(0,c[e^6518])(c[e^6481],c[e^6454]),c[e^6478],c[e^6510]),w[e^6449])||(((0,c[e^6461])(c[e^6510],c[e^6500]),c[e^6448])(c[1],c[e^6476]),
                        c[e^6482])(c[e^6477],(0,c[e^6509])(),c[5]),c[e^6469]!==-2&&(c[e^6456]!=-6?(0,c[e^6498])((((0,c[e^6472])(c[e^6440],c[5]),(0,c[e^6504])((0,c[e^6472])(c[e^6527],c[e^6449]),c[e^6494],c[e^6510],c[e^6451]),c[e^6504])(((0,c[e^6438])(c[e^6510]),c[0])(c[e^6493]),c[e^6480],c[e^6484],c[e^6521]),c[e^6505])(c[e^6464],c[e^6509]),c[e^6441],(((0,c[e^6507])((0,c[e^6495])((0,c[e^6463])(c[e^6439],c[1]),c[e^6440],c[e^6492]),c[e^6473],(0,c[e^6472])(c[e^6478],c[e^6432]),c[e^6460],c[e^6438]),c[e^6488])(c[e^6496],c[e^6475]),
                        c[e^6488])(c[e^6438],c[e^6452]),c[e^6496],c[e^6494]):(0,c[e^6474])(c[e^6463],(0,c[e^6508])(c[e^6496],c[e^6492]),((0,c[e^6479])((0,c[e^6489])(c[e^6527]),c[e^6508],(0,c[e^6491])((0,c[e^6508])(c[e^6459],c[e^6461]),c[e^6488],c[e^6483],c[e^6522]),c[e^6465],c[e^6435]),c[e^6489])(c[e^6459])*(0,c[e^6490])(c[e^6496])>>(0,c[e^6463])(c[e^6524],(0,c[e^6509])(),c[e^6459]),((0,c[e^6488])(c[e^6438],c[e^6500]),c[e^6474])(c[e^6489],(0,c[e^6508])(c[e^6496],c[e^6484]),(0,c[e^6520])(c[4],c[e^6496]),(0,c[e^6463])(c[e^6524],(0,c[e^6502])(),c[new d(w[e^6497])/(e^6809)]),c[e^6483]),c[e^6524],(0,c[e^6473])(),c[e^6459])),c[6]>=new d(w[e^6498])/(e^6809)&&((0,c[e^6491])((0,c[e^6508])(c[e^6459],c[6]),c[new d(w[e^6471])/(e^6809)],c[e^6465],c[1]),(0,c[e^6491])((0,c[e^6499])(c[e^6440],c[e^6438]),c[e^6455],c[e^6453],c[4]),1)||((0,c[e^6502])((0,c[e^6474])(c[e^6437],(0,c[4])(),c[new d(w[e^6476])/(e^6809)]),c[e^6440],c[e^6482],c[e^6453]),(0,c[e^6474])(c[e^6437],(0,c[e^6484])(),c[new d(w[e^6492])/(e^6809)]),c[e^6474])(c[e^6437],
                        (0,c[e^6520])(),c[e^6508]),c[e^6507]>-2&&(c[e^6456]!=6||((0,c[e^6474])(c[e^6437],(0,c[e^6520])(),c[e^6508]),0))&&(0,c[e^6505])(c[e^6508]),k=[]);return k};
                        var yi=function(a,b,c,d){var e=b^a;if((a>>1&6)>=3&&(a<<1&3)<3){if(!(Lz(c[w[3]])||c[w[3]][w[e^917]](w[e^930])||c[w[3]][w[e^917]](w[e^935])||c[w[3]][w[e^917]](w[e^979])))throw new g.cq(w[e^960],c[w[3]]);var f=g.Hl(c[w[3]]);c[w[e^911]]=f[w[6]];c[w[e^928]]=f[w[5]]+(f[w[e^928]]!=null?`:${'$'}{f[w[e^928]]}`:w[e^900]);var h=f[w[3]];h[w[e^917]](w[e^910])?(c[w[e^916]]=w[e^910],h=h[w[e^909]](e^909)):h[w[e^917]](w[e^939])?(c[w[e^916]]=w[e^939],h=h[w[e^909]](e^910)):h[w[e^917]](w[e^948])?(h=oF(4,e^7596,h,c),h=h[0]):(c[w[e^
                        916]]=h,h=w[e^900]);var k=c[w[5]];c[w[5]]=cs(1,e^7900,h);Object[w[e^961]](c[w[5]],oF(e^960,e^4277,f[w[2]][w[e^923]]()));Object[w[e^961]](c[w[5]],k);c[w[5]][w[e^941]]===w[e^944]&&(delete c[w[5]][w[e^941]],c[w[e^916]]+=w[e^982]);c[w[3]]=w[e^900];c[w[1]]=w[e^900];c[w[2]]&&(f=oF(e^933,e^2260,c));var l=[]}a-3>>4||d[w[4]]==0||(f=nh(16,1518,c,d),c=f[0]);a-2>>3==2&&((0,c[e^7069])(c[e^7072],c[e^7091]),(0,c[e^7084])(c[e^7107],(0,c[e^7070])(),c[e^7050]),(0,c[e^7111])(c[e^7079],c[e^7072]),(0,c[e^7042])(c[e^7119]),
                        l=[]);return l};
                        var ac=function(a,b,c,d){var e=b^a;if((a|16)==a){c[3]>-(e^3180)&&(c[e^3139]==0||((0,c[e^3186])((0,c[e^3186])((((0,c[e^3184])(c[e^3154]),c[e^3187])(c[e^3133],c[e^3198]),c[e^3124])(c[e^3181],c[e^3178]),c[e^3125],c[e^3182],c[e^3154]),c[e^3124],c[e^3115],c[e^3192]),0))&&(((0,c[e^3132])(c[e^3151],c[e^3178]),c[e^3166])(c[e^3121],(0,c[e^3153])(),c[e^3154]),((0,c[new d(w[e^3182])/(e^3981)])(c[e^3176],c[e^3192]),c[e^3124])(c[e^3147],c[e^3120])*(0,c[e^3166])(c[e^3121],(0,c[4])(),c[e^3192]));c[e^3177]!=-(e^3181)&&
                        (0,c[e^3132])(c[e^3170],c[e^3133]);c[5]!=5&&(c[e^3177]>-(e^3180)?(0,c[e^3132])(c[e^3140],c[e^3120]):(0,c[e^3125])(c[e^3104],c[e^3178]));c[e^3199]>5&&(c[e^3155]!==-6||(((((0,c[e^3186])((0,c[e^3183])(c[e^3192],c[e^3126]),c[e^3132],c[e^3160],c[e^3133]),((0,c[e^3183])(c[e^3192],c[e^3188]),c[e^3186])((0,c[e^3125])(c[e^3161],c[e^3120]),c[e^3183],c[e^3105],c[e^3185]),(0,c[e^3125])(c[e^3163],c[e^3154]),(0,c[e^3184])(c[e^3133]),c[e^3166])(c[e^3121],(0,c[e^3136])(),c[e^3133]),c[e^3183])(c[e^3192],c[e^3145]),
                        (0,c[e^3183])(c[e^3133],c[e^3195]),c[e^3132])(c[e^3141],c[e^3105]),NaN))&&(0,c[e^3150])(((((((0,c[e^3184])(c[e^3178]),c[e^3180])(c[3],c[1]),c[e^3181])(c[e^3178],c[4]),c[e^3107])(c[3],c[e^3149]),c[e^3146])(c[e^3155],c[e^3189]),c[e^3166])(c[e^3179],c[e^3111]),c[e^3115],(((0,c[e^3183])(c[e^3118],(0,c[e^3108])(),c[e^3149]),(0,c[e^3107])(c[e^3164],c[e^3119]),c[2])(c[e^3178],c[e^3110]),c[e^3161])(c[e^3198],c[e^3194]),c[e^3199],c[e^3121]);var f=[]}if((a^10)<13&&(a+6&7)>=2){for(var h=e^2502,k=[];++h-k[w[4]]-
                        (e^2470);){switch(h){case e^2525:h=e^2474;continue;case e^2557:h=e^2503;break;case e^2503:h-=e^2452;continue;case e^2492:h=e^2534;continue;case e^2472:h=e^2521}k[w[e^2452]](String[w[e^2451]](h))}f=k}a+7>>4||c[w[30]]();return f};
                        var oF=function(a,b,c,d){var e=b^a;(a^78)>=0&&((a^91)&15)<3&&(d=(d%c[w[4]]+c[w[4]])%c[w[4]],c[w[e^6120]](d,1));if((a|64)==a){var f=c[w[e^4975]](w[e^4943]),h={};for(let m=0;m<f[w[4]];m++)var k=Ju(4,e^4869,f,m,h);var l=h}(a&61)==a&&(f=c[w[e^7730]](w[e^7715],e^7719),h=c[w[e^7730]](w[e^7715],f+1),f>0&&h>0?(d[w[e^7740]]=c[w[e^7717]](0,h),c=c[w[e^7717]](h+1)):(d[w[e^7740]]=c,c=w[e^7724]),l=[c]);(a+1^1)>=a&&(a-2|37)<a&&(xi(e^2934,e^6695,c),(f=c[w[5]][w[e^2900]]||null)&&(f=sC(3,e^2686,f,c)),l=[]);(a<<2&14)>=1&&(a|4)<16&&(c=(c%d[w[4]]+d[w[4]])%d[w[4]],d[w[e^3979]](-c)[w[e^3994]]()[w[e^3999]](function(m){d[w[e^4037]](m)}));
                        return l};
                        var nh=function(a,b,c,d,e,f,h){var k=b^a;if(!(a<<1&7)){c=(c%d[w[4]]+d[w[4]])%d[w[4]];var l=d[0];d[0]=d[c];d[c]=l;var m=[c]}(a+9&14)<5&&a<<2>=-72&&(m=decodeURIComponent(c));a>>1>=-49&&(a>>1&28)<4&&c[w[4]]!=0&&(d=(d%c[w[4]]+c[w[4]])%c[w[4]],c[w[15]](0,1,c[w[15]](d,1,c[0])[0]));if((a|64)==a)for(c=(c%d[w[4]]+d[w[4]])%d[w[4]];c--;)d[w[k^8799]](d[w[k^8764]]());(a-1^11)<a&&(a+4^25)>=a&&(m=d(e,f,h));return m};
                        var cs=function(a,b,c,d,e){var f=b^a,h;(a|56)==a&&(h=encodeURIComponent(c));if((a^77)<15&&(a|1)>=12){if(d===w[f^4512]){var k;(k=e[w[f^4604]](w[f^4546]))>=0?(d=`cmo=${'$'}{e[w[f^4587]](0,k)}`,e=e[w[f^4587]](k+1)):(k=e[w[f^4604]](w[f^4521]))>=0&&(d=`cmo=${'$'}{e[w[f^4587]](0,k)}`,e=e[w[f^4587]](k+3))}c[d]=e}(a+2^14)<a&&(a-3^8)>=a&&(k=c[w[f^8563]](w[f^8558]),bs[w[f^8521]](k,3),bs[w[f^8540]](k,f^8565),bs[w[f^8495]](k,f^8546),bs[w[f^8521]](k,1),bs[w[f^8540]](k,f^8490),h=k[w[f^8518]](w[f^8558]));if((a&11)==a){k=c[w[f^7492]](w[f^7510]);var l=0;k[0]||l++;let m={};for(;l<k[w[4]];l+=2)k[l]&&cs(f^7454,f^3323,m,k[l],k[l+1]);h=m}if((a>>1&6)<4&&((a^50)&7)>=4){k=f^1117;for(l=[];++k-l[w[4]]-(f^1085);)switch(k){case f^1075:k=f^1090;default:l[w[f^1039]](String[w[f^1032]](k));case f^1091:case f^1090:case f^1149:break;case f^1126:k-=f^1105;case f^1089:case f^1088:continue;case f^1063:k=f^1073;case f^1094:}h=l}return h};
                        var MH=function(a,b,c){var d=b^a,e;a-8>>3==1&&(e=c[w[3]]?c[w[3]][w[22]](w[33]):c[w[12]]===w[33]);if(!(a<<1&7))for(var f=c[w[4]];f;)c[w[d^5449]](c[w[d^5460]](--f,1)[0]);return e};
                        var Ju=function(a,b,c,d,e,f,h,k,l){var m=b^a;if((a-4^11)>=a&&(a-6^15)<a){var p=c[d],q=p[w[m^109]](w[m^83]);q>0?cs(m^53,m^4560,e,p[w[m^122]](0,q),p[w[m^122]](q+1)):p&&(e[p]=w[m^115]);var u=[]}if((a&42)==a){p=m^2538;for(q=[];++p-q[w[4]]-(m^2442);)switch(p){case m^2448:p=m^2506;continue;case m^2545:p=m^2438;break;case m^2539:p=m^2437;continue;case m^2436:p=m^2355;case m^2513:p-=m^2448;default:q[w[m^2488]](String[w[m^2495]](p))}u=q}a-5>>4||(u=c!==null);(a|24)==a&&(u=c(h,k,l));return u};
                        var sC=function(a,b,c,d,e,f,h,k){var l=b^a;if(a+5>>2<a&&(a+1&78)>=a){var m=zG(l^260,l^4802,c);d[w[l^294]](w[l^297],m);var p=[]}(a>>1&8)<3&&a+6>=21&&(p=d(f,h,k));if((a&26)==a){var q=d[w[4]];e[w[l^3156]](function(u,v,z){this[w[l^3165]](z[v]=d[(d[w[l^3158]](u)-d[w[l^3158]](this[v])+v+q--)%d[w[4]]])},c[w[l^3157]](w[l^3144]))}if((a<<1&15)==2){xi(l^1415,l^5334,c);
                        m=c[w[l^1436]]+(c[w[l^1436]]?w[l^1497]:w[l^1452])+c[w[l^1459]]+c[w[l^1415]];if(IH(5,l^7526,c)){let u=[];g.sb(c[w[5]],(v,z)=>{v!==null&&u[w[l^1410]](`${'$'}{z}=${'$'}{v}`)});
                        m+=`?${'$'}{u[w[l^1471]](w[l^1450])}`}p=m}return p};
                        var uma=function(a,b){return yi[w[0]](this,3,6755,a,b)};
                        var aKa=function(a,b){return oF[w[0]](this,2,3974,a,b)};
                        var Dea=function(a,b){return nh[w[0]](this,77,8787,a,b)};
                        var Mba=function(){return Lba[w[0]](this,8,7892)};
                        var VIa=function(){return cs[w[0]](this,4,1049)};
                        var ${'$'}Ha=function(a,b){return oF[w[0]](this,26,6141,a,b)};
                        var Saa=function(a){return ac[w[0]](this,2,4488,a)};
                        var bKa=function(a){return MH[w[0]](this,4,5471,a)};
                        var kua=function(){return Ju[w[0]](this,2,2472)};
                        var cKa=function(a,b,c,d,e,f,h){return Ju[w[0]](this,24,6670,a,b,c,d,e,f,h)};
                        var FEa=function(a,b,c,d,e,f){return sC[w[0]](this,15,6106,a,b,c,d,e,f)};
                        var PBa=function(a,b,c,d,e){return nh[w[0]](this,29,5916,a,b,c,d,e)};
                        var ila=function(){return ac[w[0]](this,9,2447)};
                        var dKa=function(a,b,c){return sC[w[0]](this,16,3167,a,b,c)};
                        var ala=function(a,b){return nh[w[0]](this,1,6159,a,b)};

                        window.__zgOut = zG(8, 5070, "Dh2kG6RzBC2TzfqI");
                        window.__zgSummary = JSON.stringify({
                          out: window.__zgOut,
                          zgErr: window.__zgErr,
                          lbaErr: window.__lbaErr,
                          acErr: window.__acErr
                        });
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave30.test/zg-vm.html")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                val summary = runtime.evaluateJavaScript("window.__zgSummary").second
                expect(summary).toBe("""{"out":"f1RjTZazw5DFBA","zgErr":"","lbaErr":"","acErr":""}""")
            } finally {
                runtime.dispose()
            }
        }

        it("polymerMixinChainRemovesDisableUpgradeOnPreExistingDomElement", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave30Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <x-test-app disable-upgrade="true"><x-test-child disable-upgrade="true"></x-test-child></x-test-app>
                      <script>
                        (function () {
                          var bQ1 = true;
                          var uz = true;
                          var nt = function (el) { return { isConnected: !!el.isConnected }; };
                          var yf = function (fn) { return fn; };
                          var BaseMixin = function (baseClass) {
                            return class extends baseClass {
                              constructor() {
                                super();
                                this.__propsInit = false;
                                this.__propsEnabled = false;
                              }
                              _initializeProperties() { this.__propsInit = true; }
                              _enableProperties() { this.__propsEnabled = true; }
                              _canApplyPropertyDefault() { return true; }
                              connectedCallback() {
                                this.__connectedCount = (this.__connectedCount || 0) + 1;
                                this._enableProperties();
                              }
                              disconnectedCallback() {}
                              attributeChangedCallback() {}
                              _registered() {}
                              _takeAttributes() {}
                            };
                          };
                          var MixinFactory = yf(function (V) {
                            class J extends V {
                              constructor() {
                                super();
                                this._legacyForceObservedAttributes = false;
                                this.__isUpgradeDisabled = false;
                                this.__upgraded = false;
                              }
                              created() {}
                              attached() {}
                              detached() {}
                              __attributeReaction(q, C, l) {
                                if ((this.__dataAttributes && this.__dataAttributes[q]) || q === "disable-upgrade") {
                                  this.attributeChangedCallback(q, C, l, null);
                                }
                              }
                              setAttribute(q, C) {
                                if (bQ1 && !this._legacyForceObservedAttributes) {
                                  let l = this.getAttribute(q);
                                  super.setAttribute(q, C);
                                  this.__attributeReaction(q, l, String(C));
                                } else {
                                  super.setAttribute(q, C);
                                }
                              }
                              removeAttribute(q) {
                                if (bQ1 && !this._legacyForceObservedAttributes) {
                                  let C = this.getAttribute(q);
                                  super.removeAttribute(q);
                                  this.__attributeReaction(q, C, null);
                                } else {
                                  super.removeAttribute(q);
                                }
                              }
                              static get observedAttributes() {
                                return bQ1 && !this.prototype._legacyForceObservedAttributes
                                  ? (Object.prototype.hasOwnProperty.call(this, "__observedAttributes") || (this.__observedAttributes = ["disable-upgrade"]), this.__observedAttributes)
                                  : ["disable-upgrade"];
                              }
                              _enableProperties() { this.__isUpgradeDisabled || super._enableProperties(); }
                              connectedCallback() {
                                this.__needsAttributesAtConnected && this._takeAttributes();
                                if (!this.__isUpgradeDisabled) {
                                  super.connectedCallback();
                                  this.isAttached = true;
                                  this.__upgraded = true;
                                  this.attached();
                                }
                              }
                              disconnectedCallback() {
                                if (!this.__isUpgradeDisabled) {
                                  super.disconnectedCallback();
                                  this.isAttached = false;
                                  this.detached();
                                }
                              }
                              attributeChangedCallback(q, C, l, P) {
                                if (C !== l) {
                                  if (q == "disable-upgrade") {
                                    if (this.__isUpgradeDisabled && l == null) {
                                      this._initializeProperties();
                                      this.__isUpgradeDisabled = false;
                                      nt(this).isConnected && this.connectedCallback();
                                    }
                                  } else {
                                    super.attributeChangedCallback(q, C, l, P);
                                    this.attributeChanged(q, C, l);
                                  }
                                }
                              }
                              attributeChanged() {}
                              _initializeProperties() {
                                if (uz && this.hasAttribute("disable-upgrade")) {
                                  this.__isUpgradeDisabled = true;
                                } else {
                                  let q = Object.getPrototypeOf(this);
                                  Object.prototype.hasOwnProperty.call(q, "__hasRegisterFinished") || (this._registered(), q.__hasRegisterFinished = true);
                                  super._initializeProperties();
                                  this.root = this;
                                  this.created();
                                  this.__upgraded = true;
                                }
                              }
                            }
                            return J;
                          });
                          var Mixed = MixinFactory(BaseMixin(HTMLElement));
                          class XTestChild extends Mixed {}
                          class XTestApp extends Mixed {}

                          customElements.define("x-test-child", XTestChild);
                          customElements.define("x-test-app", XTestApp);

                          var appEl = document.querySelector("x-test-app");
                          var childEl = appEl.querySelector("x-test-child");
                          var beforeChild = childEl.hasAttribute("disable-upgrade");
                          var beforeApp = appEl.hasAttribute("disable-upgrade");
                          if (childEl) childEl.removeAttribute("disable-upgrade");
                          if (appEl) appEl.removeAttribute("disable-upgrade");

                          window.__w30Polymer = JSON.stringify({
                            beforeApp: beforeApp,
                            beforeChild: beforeChild,
                            afterAppHasAttr: appEl.hasAttribute("disable-upgrade"),
                            afterChildHasAttr: childEl.hasAttribute("disable-upgrade"),
                            appUpgraded: !!appEl.__upgraded,
                            childUpgraded: !!childEl.__upgraded,
                            appConnectedCount: appEl.__connectedCount || 0,
                            childConnectedCount: childEl.__connectedCount || 0,
                            appDisabledFlag: !!appEl.__isUpgradeDisabled
                          });
                        })();
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave30.test/polymer-upgrade.html")
                runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                val out = runtime.evaluateJavaScript("window.__w30Polymer").second
                expect(out).toBe(
                    """{"beforeApp":true,"beforeChild":true,"afterAppHasAttr":false,"afterChildHasAttr":false,"appUpgraded":true,"childUpgraded":true,"appConnectedCount":1,"childConnectedCount":1,"appDisabledFlag":false}"""
                )
            } finally {
                runtime.dispose()
            }
        }

        it("innerTubeRequestMachineReachesDoneThroughVxaAndMockFetch", timeoutMs = 30_000L) {
            val jsErrors = ArrayList<String>()
            val runtime = createWave30Runtime(jsErrors = jsErrors)
            try {
                val html = """
                    <!DOCTYPE html>
                    <html><body>
                      <script>
                        (function () {
                          var mockCaptured = null;
                          window.fetch = function (req) {
                            mockCaptured = {
                              isReq: req instanceof Request,
                              url: req.url,
                              method: req.method,
                              mode: req.mode,
                              credentials: req.credentials,
                              auth: req.headers ? req.headers.get("Authorization") : null,
                              ct: req.headers ? req.headers.get("Content-Type") : null
                            };
                            return req.text().then(function (bodyText) {
                              mockCaptured.bodyText = bodyText;
                              return {
                                ok: true,
                                status: 200,
                                text: function () {
                                  return Promise.resolve(")]}'\n{\"ok\":true,\"echo\":true}");
                                }
                              };
                            });
                          };

                          var H0 = class {};
                          var pwa = function () {
                            var a, b;
                            return { AS: new dw((c, d) => { a = c; b = d; }), resolve: a, reject: b };
                          };
                          var Fr = function (a) { return a != null && typeof a === "object" && typeof a.then === "function"; };
                          var dw = class {
                            constructor(a) {
                              this.j = "pending";
                              this.A = [];
                              this.B = [];
                              try { a(this.C.bind(this), this.reject.bind(this)); } catch (b) { this.reject(b); }
                            }
                            C(a) {
                              if (Fr(a) || ew(a)) hw(fw(a), this.C.bind(this), this.reject.bind(this));
                              else { this.j = "fulfilled"; this.result = a; iw(this); }
                            }
                            reject(a) { this.j = "rejected"; this.error = a; iw(this); }
                          };
                          var ew = function (a) { return a instanceof dw; };
                          var fw = function (a) { return ew(a) ? a : Fr(a) ? new dw((b, c) => { a.then(b, c); }) : new dw(b => { b(a); }); };
                          var gw = function (a) { try { return fw(a()); } catch (b) { return new dw((c, d) => { d(b); }); } };
                          var iw = function (a) {
                            if (a.j === "fulfilled") { var b = a.A; a.A = []; a.B = []; for (var c of b) c(a.result); }
                            else if (a.j === "rejected") { var c = a.B; a.A = []; a.B = []; for (var b of c) b(a.error); }
                          };
                          var hw = function (a, b, c) {
                            var { AS: d, resolve: e, reject: f } = pwa();
                            a.A.push(h => { if (b) try { e(b(h)); } catch (k) { f(k); } else e(h); });
                            a.B.push(h => { if (c) try { e(c(h)); } catch (k) { f(k); } else f(h); });
                            iw(a);
                            return d;
                          };
                          var jw = function (a, b) { return hw(a, void 0, b); };
                          var kw = function (a, b) { return uwa(b.call(a)); };
                          var lw = function (a) { return function* () { return yield { AS: fw(a) }; }(); };
                          var uwa = function (a) { return gw(() => mw(a, a.next())); };
                          var mw = function (a, b) { return b.done ? fw(b.value) : jw(hw(b.value.AS, c => mw(a, a.next(c))), c => mw(a, a.throw(c))); };
                          var swa = function (a) { return new Promise((res, rej) => { hw(a, res, rej); }); };
                          var vwa = function (a) {
                            if (!a) return {};
                            if (a instanceof Headers) {
                              let b = {};
                              a.forEach((c, d) => { b[d] = c; });
                              return b;
                            }
                            return a;
                          };
                          var Vxa = function (a, b, c) {
                            a = c;
                            if (!(a.signal == null || typeof AbortSignal !== "undefined" && a.signal instanceof AbortSignal)) {
                              let { signal: d, ...e } = a;
                              a = e;
                            }
                            return new window.Request(b, a);
                          };
                          var Xxa = class {
                            async fetch(a, b, c) {
                              if (b.signal?.aborted) return void 0;
                              a = Vxa(this, a, b);
                              let e = await fetch(a);
                              return await this.handleResponse(e, c);
                            }
                            handleResponse(a, b) {
                              return a.text().then(d => {
                                d = d.replace(")]}'", "");
                                return JSON.parse(d);
                              });
                            }
                          };

                          var Aw = class extends H0 {
                            execute(a) {
                              return kw(this, function () {
                                return function* () {
                                  var { innerTubeRequest: b, apiPath: c, clickTrackingParams: d, config: e = { vo: { identity: "ANON" } }, includeCurrentScreenNonce: f = !0 } = a;
                                  b.context || (b.context = { client: { hl: "en" } });
                                  return {
                                    nextState: "CACHE",
                                    params: {
                                      ytRequest: {
                                        input: "https://wave30.test" + c + "?prettyPrint=false",
                                        Yk: { method: "POST", mode: "same-origin", credentials: "same-origin", headers: new Headers({ "X-Init": "1" }) },
                                        innerTubeRequest: b,
                                        config: e
                                      }
                                    }
                                  };
                                }();
                              });
                            }
                          };
                          var tw = class extends H0 { execute(a) { return fw({ nextState: "LOCAL_ROUTER", params: a }); } };
                          var yw = class extends H0 { execute(a) { return fw({ nextState: "CONTEXT", params: a }); } };
                          var uw = class extends H0 {
                            constructor(plugins) { super(); this.j = plugins; }
                            execute(a) {
                              var c = this.j, d = a.ytRequest, f = [];
                              if (c && c.length > 0) {
                                for (let h of c) {
                                  c = h.tW(d);
                                  c.j && f.push(c.j);
                                }
                              }
                              return f.length > 0
                                ? kw(this, function () { return function* () { yield* lw(fw(Promise.all(f))); return { nextState: "AUTH", params: a }; }(); })
                                : fw({ nextState: "AUTH", params: a });
                            }
                          };
                          var rw = class extends H0 {
                            execute(a) {
                              return kw(this, function () {
                                return function* () {
                                  var c = a.ytRequest;
                                  var e = yield* lw(fw(Promise.resolve({ Authorization: "SAPISIDHASH test" })));
                                  var f = vwa(c.Yk?.headers);
                                  c.Yk = { ...c.Yk, headers: { ...f, "Content-Type": "application/json", ...vwa(e) } };
                                  return { nextState: "DEDUPE", params: a };
                                }();
                              });
                            }
                          };
                          var vw = class extends H0 {
                            execute(a) { return kw(this, function () { return function* () { return { nextState: "FETCH", params: a }; }(); }); }
                          };
                          var xw = class extends H0 {
                            constructor(net) { super(); this.li = net; }
                            execute(a) {
                              var b = this.li;
                              return kw(this, function () {
                                return function* () {
                                  var f = a.ytRequest;
                                  var l = JSON.stringify(f.innerTubeRequest);
                                  var m = { ...f.Yk, body: f.Yk.method === "POST" ? l : void 0 };
                                  var z = yield* lw(fw(b.fetch(f.input, m, f.config)));
                                  return { nextState: "DONE", value: z };
                                }();
                              });
                            }
                          };
                          var gob = class {
                            constructor(Rh) { this.Rh = Rh; }
                            run(a, b) {
                              var c = this;
                              return kw(this, function () {
                                return function* () {
                                  for (var d = a, e = b, f = []; ;) {
                                    f.push(String(d));
                                    e = yield* lw(c.Rh[d].execute(e));
                                    if (e.nextState === "DONE") return { states: f.concat("DONE"), value: e.value };
                                    d = e.nextState;
                                    e = e.params;
                                  }
                                }();
                              });
                            }
                          };

                          var ctxPlugins = [
                            { tW: function (d) { d.innerTubeRequest.context.p1 = true; return { j: Promise.resolve(1) }; } },
                            { tW: function (d) { d.innerTubeRequest.context.p2 = true; return { j: null }; } }
                          ];
                          var machine = new gob({
                            REQUEST_INIT: new Aw(),
                            CACHE: new tw(),
                            LOCAL_ROUTER: new yw(),
                            CONTEXT: new uw(ctxPlugins),
                            AUTH: new rw(),
                            DEDUPE: new vw(),
                            FETCH: new xw(new Xxa())
                          });

                          swa(machine.run("REQUEST_INIT", {
                            innerTubeRequest: { videoId: "aqz-KE-bpKQ" },
                            apiPath: "/youtubei/v1/player"
                          })).then(function (res) {
                            window.__w30InnerTube = JSON.stringify({
                              states: res.states,
                              value: res.value,
                              captured: mockCaptured
                            });
                          }, function (err) {
                            window.__w30InnerTube = "ERR:" + String(err && err.message ? err.message : err);
                          });
                        })();
                      </script>
                    </body></html>
                """.trimIndent()
                runtime.loadHtml(html, "https://wave30.test/innertube.html")
                for (i in 0 until 12) runtime.stepPeriodicTick(16f)

                expect(jsErrors).toEqual(emptyList<String>())
                val out = runtime.evaluateJavaScript("window.__w30InnerTube").second
                expect(out).toBe(
                    """{"states":["REQUEST_INIT","CACHE","LOCAL_ROUTER","CONTEXT","AUTH","DEDUPE","FETCH","DONE"],"value":{"ok":true,"echo":true},"captured":{"isReq":true,"url":"https://wave30.test/youtubei/v1/player?prettyPrint=false","method":"POST","mode":"same-origin","credentials":"same-origin","auth":"SAPISIDHASH test","ct":"application/json","bodyText":"{\"videoId\":\"aqz-KE-bpKQ\",\"context\":{\"client\":{\"hl\":\"en\"},\"p1\":true,\"p2\":true}}"}}"""
                )
            } finally {
                runtime.dispose()
            }
        }
    }
