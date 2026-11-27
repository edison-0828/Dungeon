(function () {
    'use strict';
    document.documentElement.lang = 'zh-CN';
    function fitViewport() {
        var viewport = window.visualViewport;
        document.documentElement.style.setProperty('--game-vw', (viewport ? viewport.width : window.innerWidth) + 'px');
        document.documentElement.style.setProperty('--game-vh', (viewport ? viewport.height : window.innerHeight) + 'px');
    }
    fitViewport();
    window.addEventListener('resize', fitViewport);
    if (window.visualViewport) window.visualViewport.addEventListener('resize', fitViewport);
})();
