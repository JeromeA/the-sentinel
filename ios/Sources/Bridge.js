/* Native app bridge. No DOM, WebView, network, Three.js or audio in the game rules. */
(function (S) {
    'use strict';
    let game, meshes;
    const cross = (a,b) => [a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0]];
    const dot = (a,b) => a.reduce((sum,n,i)=>sum+n*b[i],0);
    const sub = (a,b) => a.map((n,i)=>n-b[i]);
    function triangle(origin, direction, a,b,c) {
        const e=sub(b,a),f=sub(c,a),p=cross(direction,f),det=dot(e,p);
        if(Math.abs(det)<1e-10)return Infinity;
        const t=sub(origin,a),u=dot(t,p)/det;
        if(u < -1e-7 || u>1+1e-7)return Infinity;
        const q=cross(t,e),v=dot(direction,q)/det;
        if(v < -1e-7 || u+v>1+1e-7)return Infinity;
        const distance=dot(f,q)/det;return distance>1e-6?distance:Infinity;
    }
    function terrain() {
        const w=game.landscape, result=[];
        for(let y=0;y<31;y++)for(let x=0;x<31;x++) {
            const p=[[x,w.height(x,y),-y],[x+1,w.height(x+1,y),-y],
                [x,w.height(x,y+1),-y-1],[x+1,w.height(x+1,y+1),-y-1]];
            const shape=w.shape(x,y),topology=S.World.TERRAIN_TOPOLOGY[shape];
            topology.triangles.forEach((indices,t)=>result.push({x,y,shape,t,
                hidden:topology.singleQuad?topology.interiorEdges[t]:-1,points:indices.map(i=>p[i])}));
        }
        return result;
    }
    let triangles=[];
    function pick(direction) {
        if(!game || !game.player || !Array.isArray(direction) || direction.length!==3 ||
            !direction.every(Number.isFinite))return null;
        const p=game.player,origin=[p.x+.5,p.elevation,-p.y-.5];
        let nearest=100,contact=null;
        function test(points,x,y,support) {
            if(x===p.x && y===p.y)return;
            const distance=triangle(origin,direction,...points);
            if(distance>=nearest)return;
            nearest=distance;
            contact={x,y,supportId:support?support.id:null,downward:direction[1]<0,
                kind:!support?'ground':support.model===3?'boulder':'pedestal',
                point:{x:origin[0]+direction[0]*distance,y:-origin[2]-direction[2]*distance,
                    elevation:origin[1]+direction[1]*distance}};
        }
        for(const t of triangles)test(t.points,t.x,t.y,null);
        for(const o of game.landscape.objects) {
            if(!o || ![3,6].includes(o.model))continue;
            const a=-o.headingTurns*Math.PI*2,c=Math.cos(a),s=Math.sin(a),mesh=meshes[o.model];
            const points=mesh.vertices.map(v=>[c*v[0]+s*v[2]+o.x+.5,v[1]+o.elevation,-s*v[0]+c*v[2]-o.y-.5]);
            for(const face of mesh.faces)for(let k=1;k+1<face.length;k++)
                test([points[face[0]],points[face[k]],points[face[k+1]]],o.x,o.y,o);
        }
        return contact;
    }
    const api = S.Native = {
        configure(data) {meshes=data;},
        preview(number) {game=new S.Game(number);triangles=terrain();return api.world();},
        world() {return {terrain:triangles,sentryCount:game.landscape.sentryCount};},
        start() {game.start();},
        heading(turns) {if(game && game.player)game.player.headingTurns=turns;},
        tick(count) {for(let i=0;i<count && game.status==='playing';i++)game.tick();},
        action(name,direction) {return game.action(name,pick(direction));},
        state(direction) {
            if(!game)return {};
            const contact=direction?pick(direction):null;
            const object=contact?game.landscape.head(contact.x,contact.y):null;
            return {...game.snapshot(),objects:game.landscape.objects.filter(Boolean),
                player:game.player?{...game.player}:null,lossReason:game.lossReason||'',
                lossModel:game.lossModel??5,nextNumber:game.nextNumber??0,
                target:object?S.World.MODEL_INFO[object.model].label:contact?'EMPTY SQUARE':'',
                valid:game.canUseContact(contact),sentryCount:game.landscape.sentryCount};
        },
        events() {return game?game.takeEvents():[];},
        save() {
            if(!game)return '';
            const w=game.landscape;
            return JSON.stringify({...game,events:[],landscape:{...w,heights:Array.from(w.heights),
                shapes:Array.from(w.shapes),heads:Array.from(w.heads)}});
        },
        restore(json) {
            try {
            const saved=JSON.parse(json),fresh=new S.Game(saved.number),world=fresh.landscape;
            if(saved.status!=="playing" || !saved.landscape || saved.landscape.heights.length!==1024 ||
                saved.landscape.shapes.length!==961 || saved.landscape.heads.length!==961 ||
                saved.landscape.objects.length!==64 || !saved.landscape.objects[saved.playerId])return null;
            const random=world.random;Object.assign(random,saved.landscape.random);
            Object.assign(world,saved.landscape,{random,heights:Uint8Array.from(saved.landscape.heights),
                shapes:Uint8Array.from(saved.landscape.shapes),heads:Int16Array.from(saved.landscape.heads)});
            Object.assign(fresh,saved,{landscape:world,events:[]});game=fresh;triangles=terrain();
            return api.world();
            } catch (_) {return null;}
        }
    };
}(window.Sentinel));
