package kr.moa.cine;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import java.util.*;
import java.util.function.*;
import static android.view.Gravity.*;
import static android.view.ViewGroup.LayoutParams.*;
import static kr.moa.cine.Ui.*;
/** One settings home. Every page here opens with or without a video; what belongs to one film stays in the player. */
final class Setup {
    final Main m;final SharedPreferences p;
    Setup(Main main){m=main;p=main.prefs;}

    /** Title, what is set now, and an arrow. The page underneath stays open, so closing goes one step back. */
    TextView item(Ui.Sheet sh,String title,Supplier<String> state,Runnable open){
        LinearLayout r=m.put(sh.body,m.row(),MATCH_PARENT,WRAP_CONTENT);r.setMinimumHeight(m.d(58));m.pad(r,15,8,8);
        m.tap(r,m.box(SURF,13),13,open);
        LinearLayout text=m.put(r,m.col(),0,WRAP_CONTENT,1);
        m.put(text,m.txt(title,15,FG,true),MATCH_PARENT,WRAP_CONTENT);
        TextView now=m.put(text,m.txt("",12,SUB,false),MATCH_PARENT,WRAP_CONTENT);m.pad(now,0,4,0);
        m.put(r,m.glyph("next",DIM,16,"열기",null),22,30);m.gap(sh.body,7);
        m.watchSheet(sh,()->{
            String s=state.get();if(!s.contentEquals(now.getText()))now.setText(s);
            now.setVisibility(s.isEmpty()?android.view.View.GONE:android.view.View.VISIBLE);
        });
        return now;
    }
    void toggle(Ui.Sheet sh,String title,String note,BooleanSupplier on,Runnable flip){
        TextView now=item(sh,title,()->(on.getAsBoolean()?"켜짐":"꺼짐")+(note.isEmpty()?"":" · "+note),flip);
        m.watchSheet(sh,()->now.setTextColor(on.getAsBoolean()?MINT:SUB));
    }
    void head(Ui.Sheet sh,String s){m.gap(sh.body,6);m.put(sh.body,m.one(s,13,MINT,true),MATCH_PARENT,30);}

    void home(){
        Ui.Sheet sh=m.new Sheet("설정");
        item(sh,"번역 순서",this::orderNow,this::order);
        item(sh,"AI 계정",this::accountsNow,this::accounts);
        item(sh,"실시간 자막",this::liveNow,this::live);
        item(sh,"자막 파일 만들기",()->"영상 전체 자막을 만들 때 쓰는 번역",this::batch);
        item(sh,"자막 모양",()->SIZES[m.sizeIndex]+" · 배경 "+(p.getBoolean("dark",true)?"켜짐":"꺼짐")+" · 원문 "+(m.dual?"켜짐":"꺼짐"),this::look);
        item(sh,"말투와 표현 사전",()->TALK[p.getInt("talk18",0)]+" · 내 표현 "+m.lexiconSize()+"개",this::words);
        item(sh,"사용량과 비용",()->"오늘 Groq "+OnlineTranslator.today(p.getString("chatDay.5",""))+"회 · Gemini "+p.getString("gemTotal."+Limits.day(),"0")+"회",this::usage);
        item(sh,"기기 모델",m::deviceSummary,this::models);
        item(sh,"문제 해결",()->"진단 기록 "+(p.getBoolean("diag19",false)?"켜짐":"꺼짐")+" · 저장 공간",this::repair);
        sh.show();
    }
    static final String[] SIZES={"작게","보통","크게","아주 크게"},TALK={"자동","해요체","반말"};

    // ---- order ----
    String orderNow(){return p.getBoolean("voice198",false)&&OnlineKey.enabled(p,true)?"Gemini가 음성을 직접 듣기":ChainRouter.label(OnlineKey.current(p));}
    static final int[][] PRESETS={{5,3,1,-1},{3,5,1,-1},{5,1,3,-1},{-1}};
    void order(){
        Ui.Sheet sh=m.new Sheet("번역 순서");
        sh.desc("위에서부터 차례로 번역합니다. 늦거나 한도에 걸리면 바로 아래가 맡습니다.");
        List<Integer> on=new ArrayList<>(OnlineKey.current(p));
        LinearLayout list=m.col();
        Runnable[] draw={null};
        head(sh,"빠른 선택");
        for(int i=0;i<PRESETS.length;i+=2){
            LinearLayout r=m.put(sh.body,m.row(),MATCH_PARENT,46);
            for(int j=i;j<i+2;j++){
                List<Integer> want=new ArrayList<>();for(int n:PRESETS[j])want.add(n);
                String name=want.size()==1?"기기만 · 인터넷 없이":ChainRouter.label(want.subList(0,3));
                TextView b=m.btn(name,12,FG,SURF,11,()->{on.clear();on.addAll(want);draw[0].run();});
                b.setPadding(m.d(4),0,m.d(4),0);b.setSingleLine(false);b.setMaxLines(2);b.setAutoSizeTextTypeUniformWithConfiguration(9,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                m.put(r,b,0,MATCH_PARENT,1);if(j>i)m.margins(b,7,0,0,0);
                m.watchSheet(sh,()->{b.setTextColor(on.equals(want)?MINT:LIT);b.setSelected(on.equals(want));});
            }
            m.gap(sh.body,7);
        }
        head(sh,"내 순서");
        m.put(sh.body,list,MATCH_PARENT,WRAP_CONTENT);
        LinearLayout share=m.col();
        share.addView(m.txt("DeepL이 대신할 양",13,SUB,false));m.gap(share,6);
        int saved=p.getInt("deepShare202",10);int[] part={saved>=100?2:saved>=50?1:0};
        m.choices(m.put(share,m.row(),MATCH_PARENT,42),new String[]{"10%까지","50%까지","제한 없음"},part,()->{});
        m.gap(share,10);
        draw[0]=()->{
            list.removeAllViews();
            for(int i=0;i<on.size();i++)place(list,on,i,draw[0]);
            boolean title=false;
            for(int n:ChainRouter.KNOWN)if(!on.contains(n)){
                if(!title){title=true;TextView t=m.put(list,m.one("사용 안 함",12,DIM,true),MATCH_PARENT,30);t.setPadding(m.d(2),0,0,0);}
                LinearLayout r=m.put(list,m.row(),MATCH_PARENT,48);m.pad(r,15,0,0);
                m.put(r,m.one(title(n),14,SUB,false),0,MATCH_PARENT,1);
                TextView add=m.put(r,m.btn("추가",13,MINT,SURF,10,()->{
                    int end=on.size();if(n!=ChainRouter.DEVICE&&end>0&&on.get(end-1)==ChainRouter.DEVICE)end--;
                    on.add(end,n);draw[0].run();
                    if(n!=ChainRouter.DEVICE&&!OnlineKey.has(p,n))m.keyEditor(true,n,false,draw[0]);
                }),64,38);
                add.setContentDescription(title(n)+" 추가");
            }
            int deep=on.indexOf(1),first=0;while(first<on.size()&&on.get(first)==ChainRouter.DEVICE)first++;
            share.setVisibility(deep>first?android.view.View.VISIBLE:android.view.View.GONE);
        };
        draw[0].run();
        m.put(sh.body,share,MATCH_PARENT,WRAP_CONTENT);
        TextView now=m.put(sh.body,m.txt("",12,SUB,false),MATCH_PARENT,WRAP_CONTENT);m.pad(now,2,4,10);
        m.watchSheet(sh,()->now.setText("지금 사용 중 · "+orderNow()));
        m.put(sh.body,m.primary("이 순서 사용",()->use(on,new int[]{10,50,100}[part[0]],sh.dia::dismiss)),MATCH_PARENT,50);
        m.gap(sh.body,12);
        toggle(sh,"Gemini가 음성을 직접 듣기","일본어 전용 · 위 순서 대신 사용 · 데이터 사용 많음",()->p.getBoolean("voice198",false)&&OnlineKey.enabled(p,true),this::voice);
        sh.show();
    }
    static String title(int n){return n==ChainRouter.DEVICE?"기기 번역":n==5?"Groq":n==2?"GPT":OnlineTranslator.NAMES[n];}
    String about(List<Integer> on,int i){
        int n=on.get(i),first=0;while(first<on.size()&&on.get(first)==ChainRouter.DEVICE)first++;
        if(n==ChainRouter.DEVICE)return on.size()==1?"인터넷 없이 무료로 번역":i==0?"바로 보여 주고 AI 번역이 오면 바꿈":i==on.size()-1?"AI가 모두 막혔을 때":"위 AI가 막히면 먼저 표시, 아래 AI가 오면 바꿈";
        if(!OnlineKey.has(p,n))return "키 없음 · 눌러서 연결 (없으면 건너뜀)";
        if(n==1)return i==first?"모든 대사를 번역 · 크레딧 사용 많음":"위 AI가 늦거나 막힌 대사만";
        return n==5?"무료 하루 100회 · 오늘 "+OnlineTranslator.today(p.getString("chatDay.5",""))+"회":
            n==3?"오늘 "+p.getString("gemTotal."+Limits.day(),"0")+"회":"사용한 만큼 요금";
    }
    private void place(LinearLayout list,List<Integer> on,int i,Runnable draw){
        int n=on.get(i);boolean ready=n==ChainRouter.DEVICE||OnlineKey.has(p,n);
        LinearLayout r=m.put(list,m.row(),MATCH_PARENT,WRAP_CONTENT);r.setMinimumHeight(m.d(58));m.pad(r,8,6,6);
        if(ready)r.setBackground(m.box(SURF,13));else m.tap(r,m.box(SURF,13),13,()->m.keyEditor(true,n,false,draw));
        TextView num=m.put(r,m.one(""+(i+1),14,ready?MINT:DIM,true),28,30);num.setGravity(CENTER);
        LinearLayout text=m.put(r,m.col(),0,WRAP_CONTENT,1);
        m.put(text,m.one(title(n),15,ready?FG:SUB,true),MATCH_PARENT,WRAP_CONTENT);
        TextView note=m.put(text,m.txt(about(on,i),12,ready?SUB:LIT,false),MATCH_PARENT,WRAP_CONTENT);m.pad(note,0,3,0);
        move(r,"▲",title(n)+" 위로",i>0,()->{Collections.swap(on,i,i-1);draw.run();});
        move(r,"▼",title(n)+" 아래로",i<on.size()-1,()->{Collections.swap(on,i,i+1);draw.run();});
        move(r,"✕",title(n)+" 빼기",true,()->{on.remove(i);draw.run();});
        m.gap(list,7);
    }
    private void move(LinearLayout r,String s,String what,boolean can,Runnable run){
        TextView b=m.put(r,m.btn(s,14,can?LIT:EDGE,0,10,()->{if(can)run.run();}),42,46);
        b.setPadding(0,0,0,0);b.setEnabled(can);b.setContentDescription(what);
    }
    void use(List<Integer> on,int share,Runnable done){
        List<Integer> net=new ArrayList<>(on);net.remove((Integer)ChainRouter.DEVICE);
        if(on.isEmpty()){m.toast("번역 방법을 하나 이상 추가하세요.");return;}
        if(!on.contains(ChainRouter.DEVICE)&&net.stream().noneMatch(n->OnlineKey.has(p,n))){m.toast("키를 연결하거나 기기 번역을 추가하세요.");return;}
        StringJoiner names=new StringJoiner(", ");boolean paid=false;
        for(int n:net)if(!p.getBoolean("ok202."+n,false)){names.add(title(n));paid|=n!=5;}
        Runnable save=()->{
            SharedPreferences.Editor e=p.edit().putString("chain202",ChainRouter.write(on)).putInt("deepShare202",share)
                .putString("liveMode198",net.isEmpty()?"offline":"custom").putBoolean("textLive198",!net.isEmpty()).putBoolean("voice198",false);
            for(int n:net)e.putBoolean("ok202."+n,true);
            // The old "no DeepL" switch now follows the order, so listening to audio keeps the same choice.
            if(!net.isEmpty())e.putBoolean("protect199",!net.contains(1));
            e.apply();done.run();
            int[] pair=languages();
            m.toast(net.isEmpty()||Lang.scene(Main.CODES[pair[0]],Main.CODES[pair[1]])?"번역 순서를 바꿨습니다.":"AI 번역은 일본어·영어·중국어를 한국어로 옮길 때만 사용합니다.");
        };
        if(names.length()==0)save.run();
        else m.confirm("대사를 보내는 데 동의하시나요?",names+"에 번역할 대사와 앞뒤 문맥을 보냅니다. DeepL을 뺀 AI에는 화자 추정값, 관련 용어와 말투도 보냅니다. 위 서비스가 늦거나 막힐 때만 아래 서비스로 보냅니다. 영상 화면·음성·파일명·URI는 보내지 않습니다."
            +(paid?" 서비스에 따라 요금이나 크레딧이 사용될 수 있습니다.":""),"동의하고 사용",save);
    }
    void voice(){
        if(p.getBoolean("voice198",false)&&OnlineKey.enabled(p,true)){
            boolean mine=!p.getString("chain202","").isEmpty()&&!p.getString("chain202","").equals("-1");
            p.edit().putBoolean("voice198",false).putString("liveMode198",mine?"custom":"auto").apply();return;
        }
        if(!OnlineKey.has(p,3)){m.keyEditor(true,3,false,()->{});return;}
        boolean paired=OnlineKey.has(p,1)&&!p.getBoolean("protect199",false);String ok="ok198.voice."+paired;
        Runnable save=()->{
            p.edit().putBoolean(ok,true).putString("liveMode198","voice").putBoolean("textLive198",true).putInt("liveService198",3)
                .putBoolean("dualText198",paired).putBoolean("voice198",true).putInt("order198",1).putInt("liveLang",3).putInt("liveTarget",1).apply();
            m.liveLang=3;m.liveTarget=1;
        };
        if(p.getBoolean(ok,false))save.run();
        else m.confirm("음성을 보내는 데 동의하시나요?","Gemini가 발화 구간의 음성을 직접 듣습니다. 음성과 문맥, 관련 용어와 말투를 전송합니다."
            +(paired?" 지연·한도 또는 오류 시 DeepL에 대상 문장과 문맥을 전송합니다.":"")+" 영상 화면·파일명·URI는 보내지 않습니다. 서비스 요금이 발생할 수 있습니다.","동의하고 켜기",save);
    }

    // ---- accounts ----
    String accountsNow(){
        StringJoiner s=new StringJoiner(" · ");for(int n:new int[]{5,3,1,2,4,0})if(OnlineKey.has(p,n))s.add(title(n));
        return s.length()==0?"연결한 서비스 없음":s+" 연결됨";
    }
    void accounts(){
        Ui.Sheet sh=m.new Sheet("AI 계정");
        sh.desc("키는 이 기기에 암호화해 저장합니다.");
        for(int n:new int[]{5,3,1,2,4,0})item(sh,title(n)+(n==5?" · 무료 등급":n==2||n==4?" · 유료":""),
            ()->!OnlineKey.has(p,n)?"연결 전 · 눌러서 키 등록":"키 저장됨 "+(p.getString("test198."+n,"").isEmpty()?"":"· "+p.getString("test198."+n,"")),
            ()->{if(OnlineKey.has(p,n))account(n);else m.keyEditor(true,n,false,()->{});});
        m.put(sh.body,m.btn("모든 키 삭제",13,SUB,0,10,()->m.confirm("모든 키 삭제","온라인 번역을 끄고 모든 서비스의 저장 키를 지웁니다.","삭제",()->OnlineKey.clear(p))),MATCH_PARENT,44);
        sh.show();
    }
    void account(int n){
        Ui.Sheet sh=m.new Sheet(title(n));
        sh.desc(n==3?"무료·유료 등급은 Google AI Studio에서 확인하세요.":n==1?m.usage198():Main.serviceNote(n));
        item(sh,"연결 테스트",()->p.getString("test198."+n,"예문 한 줄로 확인"),()->m.testConnection(OnlineKey.open(p,()->m.isDestroyed(),Collections.emptyMap(),true,n)));
        if(n==3){
            item(sh,"실시간 모델",()->OnlineKey.model(p,true).isEmpty()?"자동 (권장)":OnlineKey.model(p,true),()->m.selectGemini(true));
            item(sh,"자막 파일 모델",()->OnlineKey.model(p,false).isEmpty()?"자동 (권장)":OnlineKey.model(p,false),()->m.selectGemini(false));
        }
        item(sh,"키 바꾸기",()->"",()->m.keyEditor(true,n,false,()->{}));
        item(sh,"키 삭제",()->"",()->m.confirm(title(n)+" 키 삭제","이 서비스의 저장 키만 삭제합니다. 번역 순서에서는 건너뜁니다.","삭제",()->{OnlineKey.removeKey(p,n);sh.dia.dismiss();}));
        sh.show();
    }

    // ---- live ----
    int[] languages(){return m.data!=null?new int[]{m.liveLang,m.liveTarget}:new int[]{p.getInt("liveLang",3),p.getInt("liveTarget",1)};}
    static final String[] EARS={"Base","Small","Tiny","SenseVoice"};
    int ear(){return m.data!=null?m.liveModel:p.getInt("live192",0);}
    boolean sync(){return m.data!=null?m.waitSync:p.getBoolean("sync",false);}
    String liveNow(){
        int[] l=languages();
        return Main.LANG[l[0]]+(l[1]==0?"":" → "+Main.OUTPUT[l[1]])+" · "+EARS[Math.min(3,ear())]+" · "+(sync()?"자막 맞춰 재생":"바로 재생");
    }
    void live(){
        Ui.Sheet sh=m.new Sheet("실시간 자막");
        int[] l=languages(),src={l[0]},dst={l[1]},model={ear()},wait={sync()?0:1};
        boolean direct=p.getBoolean("direct15",true);int talk=p.getInt("talk18",0);
        if(m.live!=null)item(sh,"번역 사용 내역",()->m.live==null||m.live.shares.isEmpty()?"지금 상태와 대체 이유":m.live.shares,m::status198);
        head(sh,"영상 음성 → 한국어");
        int[] codes={3,2,4,0},pick={0};
        LinearLayout speech=m.put(sh.body,m.row(),MATCH_PARENT,44);
        m.choices(speech,new String[]{"일본어","영어","중국어","자동 감지"},pick,()->{src[0]=codes[pick[0]];dst[0]=1;if(src[0]!=3&&model[0]==3)model[0]=0;});
        m.watchSheet(sh,()->{int n=-1;for(int i=0;i<4;i++)if(codes[i]==src[0]&&dst[0]==1)n=i;m.paintChoices(speech,n);});
        head(sh,"재생 시작");
        m.choices(m.put(sh.body,m.row(),MATCH_PARENT,44),new String[]{"자막 맞춰 재생","바로 재생"},wait,()->{});
        head(sh,"미리 준비");
        int[] lead={Math.max(0,Math.min(2,p.getInt("ahead198",90)/30-1))};
        m.choices(m.put(sh.body,m.row(),MATCH_PARENT,44),new String[]{"30초","60초","90초"},lead,()->p.edit().putInt("ahead198",(lead[0]+1)*30).apply());
        m.gap(sh.body,12);
        item(sh,"번역 순서",this::orderNow,this::order);
        item(sh,"음성 인식과 다른 언어",()->EARS[Math.min(3,model[0])]+" · "+Main.LANG[src[0]]+" → "+Main.OUTPUT[dst[0]],()->{
            Ui.Sheet sub=m.new Sheet("음성 인식과 언어");m.modelControls(sub,src,dst,model,false,true);sub.show();
        });
        toggle(sh,"영어·중국어 대사를 AI로 번역","끄면 기기 언어팩 사용",()->p.getBoolean("ok200.lang",false),()->{
            if(p.getBoolean("ok200.lang",false))p.edit().putBoolean("ok200.lang",false).apply();
            else if(!OnlineKey.enabled(p,true))m.toast("번역 순서에 AI를 먼저 추가하세요.");
            else{p.edit().remove("ok200.lang").apply();m.foreignConsent(true,"en","ko",()->{});}
        });
        item(sh,"화면 안내 표시",()->new String[]{"자동","항상 표시","오류만","숨김"}[p.getInt("status199",0)],m::chipSettings);
        m.put(sh.body,m.primary("적용",()->{
            sh.dia.dismiss();
            boolean open=m.data!=null,restart=open&&(talk!=p.getInt("talk18",0)||direct!=p.getBoolean("direct15",true)||src[0]!=m.liveLang||dst[0]!=m.liveTarget||model[0]!=m.liveModel);
            p.edit().putInt("liveLang",src[0]).putInt("liveTarget",dst[0]).putBoolean("sync",wait[0]==0).putInt("live192",model[0]).apply();
            if(open){
                m.liveLang=src[0];m.liveTarget=dst[0];m.liveModel=model[0];m.waitSync=wait[0]==0;if(!m.waitSync)m.releaseWait();
                // A changed order or key restarts the session by itself once every sheet is closed.
                if(restart&&m.live!=null)m.restartLive();else m.liveUI();
            }
            m.foreignConsent(true,Main.CODES[src[0]],Main.CODES[dst[0]],()->{});
        }),MATCH_PARENT,50);
        sh.show();
    }

    // ---- everything else ----
    void batch(){
        Ui.Sheet sh=m.new Sheet("자막 파일 만들기");
        sh.desc("영상 전체 자막을 만들 때 쓰는 설정입니다. 실시간 번역 순서와 따로 저장합니다.");
        int[] src={3},dst={1},model={m.batchModel()};int before=model[0];
        m.cards(sh,src,dst,model);
        m.watchSheet(sh,()->{if(model[0]!=before)p.edit().putInt("jpModel19",model[0]).apply();});
        sh.show();
    }
    void look(){
        Ui.Sheet sh=m.new Sheet("자막 모양");
        head(sh,"글자 크기");int[] size={m.sizeIndex};
        m.choices(m.put(sh.body,m.row(),MATCH_PARENT,44),SIZES,size,()->{m.sizeIndex=size[0];p.edit().putInt("size",size[0]).apply();if(m.data!=null)m.styleSub();});
        m.gap(sh.body,12);
        toggle(sh,"검은색 자막 배경","",()->p.getBoolean("dark",true),()->{p.edit().putBoolean("dark",!p.getBoolean("dark",true)).apply();if(m.data!=null)m.styleSub();});
        toggle(sh,"목록에서 원문 함께 보기","영상 화면과 내보낸 자막은 번역문만 표시",()->m.dual,m::changeDual);
        sh.show();
    }
    void words(){
        Ui.Sheet sh=m.new Sheet("말투와 표현 사전");
        m.styleControls(sh);
        item(sh,"내 표현 사전",()->m.lexiconSize()+"개 · 이름과 용어를 원하는 말로 고정",()->m.lexicon(null));
        toggle(sh,"회화와 수량 표현 보정","일본어 기기 번역에 적용",()->p.getBoolean("phrases18",true),()->p.edit().putBoolean("phrases18",!p.getBoolean("phrases18",true)).apply());
        sh.show();
    }
    void usage(){
        Ui.Sheet sh=m.new Sheet("사용량과 비용");
        sh.desc(m.usage198().replace("  |  ","\n"));sh.desc(CostMeter.summary());
        item(sh,"Gemini 예산 상한",()->{String a=p.getString("dayWon",""),b=p.getString("monthWon","");return "하루 "+(a.isEmpty()?"제한 없음":a+"원")+" · 한 달 "+(b.isEmpty()?"제한 없음":b+"원");},m::budget);
        item(sh,"영상별 비용과 단가",()->"추정 금액",m::costSettings);
        sh.show();
    }
    void models(){
        Ui.Sheet sh=m.new Sheet("기기 모델");
        head(sh,"음성 인식");m.speechModels(sh);
        head(sh,"기기 번역");
        item(sh,"일한 전용 번역",()->JaKoPack.ready(JaKoPack.directory(m.getNoBackupFilesDir()))?"설치됨":"약 321MB",()->{
            Ui.Sheet pack=m.new Sheet("일한 전용 번역");m.modelControls(pack,new int[]{3},new int[]{1},new int[]{0},true);pack.show();
        });
        item(sh,"고품질 번역 Hy-MT2",()->"자막 파일 전용 · "+(LlamaPack.ready(LlamaPack.directory(m.getNoBackupFilesDir()))?"설치됨":"약 1.1GB"),()->{
            Ui.Sheet llm=m.new Sheet("고품질 번역 Hy-MT2");m.llmSettings(llm);llm.show();
        });
        sh.show();
    }
    void repair(){
        Ui.Sheet sh=m.new Sheet("문제 해결");
        m.onlineSettings(sh);
        item(sh,"드라이브 임시 영상 정리",()->"저장한 자막은 유지",m::cleanCloud);
        sh.show();
    }
}
