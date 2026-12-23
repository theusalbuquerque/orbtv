package com.vibe.tvlauncher.preview;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;
import javax.xml.parsers.SAXParserFactory;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

/** Offline selection, public Atom feeds and per-profile ranking. No account credentials. */
final class VideoFeed {
    static final Pattern CHANNEL=Pattern.compile("UC[A-Za-z0-9_-]{22}");
    static final Pattern VIDEO=Pattern.compile("[A-Za-z0-9_-]{11}");
    static final class Clip {
        final String id,title,channel,duration,cid;
        Clip(String id,String title){this(id,title,"","","");}
        Clip(String id,String title,String channel,String duration){this(id,title,channel,duration,"");}
        Clip(String id,String title,String channel,String duration,String cid){
            this.id=id;this.title=clean(title);this.channel=clean(channel);this.duration=clean(duration);this.cid=cid;
        }
        String group(){return channel.isEmpty()?id:channel.toLowerCase(Locale.ROOT);}
        String topic(){String topic=topics.get(cid);return topic==null?"":topic;}
    }
    static String clean(String text){
        String s=text.replace('\n',' ').replace('\t',' ').replace('\r',' ').trim();
        return s.substring(0,Math.min(s.length(),240));
    }
    static final LinkedHashMap<String,String> topics=new LinkedHashMap<>();
    static final List<Clip> initial=new ArrayList<>();
    static void seed(String cid,String name,String topic,String... items){
        topics.put(cid,topic);
        for(int i=0;i<items.length;i+=2)initial.add(new Clip(items[i],items[i+1],name,"",cid));
    }
    static {
        seed("UCc1l5mTmAv2GC_PXrBpqyKQ", "Netflix Brasil", "Cinema e séries", "dhFEleeTkfA", "FERNANDA TORRES NARRA UM NOVO DOCUMENTÁRIO DE ONÇAS", "Id3koLVFMew", "RECAP pra 6ª temporada de Emily em Paris 🇫🇷🥐✨", "jWH-bg7Y-Ac", "BRUNO GAGLIASSO IMPROVISA EM CENA");
        seed("UC_Fk7hHbl7vv_7K8tYqJd5A", "SpaceToday", "Astronomia", "Ne0r5XYACw8", "DESCOBERTA HISTÓRICA!! O JAMES WEBB PODE TER ENCONTRADO AS PRIMEIRAS ESTRELAS DO UNIVERSO!!!", "gYrx_qa2lnU", "NANCY GRACE ROMAN REVELA O ESPETÁCULO DA FORMAÇÃO DE ESTRELAS NA NEBULOSA DE ORION!!!", "ajLqXE695bQ", "MOON BASE: CONGRESSO DOS EUA APROVA PROJETO DE BASE NA LUA !!!!");
        seed("UC_bXJnsgwOqEPA_-6N6faKw", "Canaltech", "Tecnologia", "gF7MNaYfXiE", "Tenho R$ 1.500: QUAL celular eu compro?", "-AsmvSheQsY", "Por que \"vendem\" para você inteligência artificial offline se a nuvem já faz tudo MELHOR?", "0tOjwqdhztE", "Testamos 3 smartwatches da Amazfit na pista da Netshoes Run");
        seed("UCIzAIM-zatIDHErC0Z23hbQ", "Música Multishow", "Música", "WNU1OgEzWzY", "Chappell Roan - HOT TO GO! | Lollapalooza 2026 | #Shorts", "BK2ZIPe2rrs", "IZA - Mó Paz (Ao Vivo) | Música Boa Ao Vivo | #Shorts", "cFa39-fejS0", "Xuxa - Ilariê (Ao Vivo) | Xuxa - O Último Voo da Nave | #Shorts");
        seed("UCn9Erjy00mpnWeLnRqhsA1g", "Ciência Todo Dia", "Ciência", "kv8DMhGeIm0", "As máquinas NÃO APRENDEM como você imagina", "qeiYrLOg5xk", "GALÁXIAS são muito MAIORES do que pensávamos", "4FMy8hb08jU", "Quanto espaço TODA a HUMANIDADE ocupa?");
        seed("UCItRs-h8YU1wRRfP637614w", "Marvel Brasil", "Cinema e séries", "QJimPzNc3gQ", "Seu Amigão da Vizinhança Homem-Aranha | Trailer Oficial Dublado | Disney+", "D7L2oVHUE3g", "Vingadores: Doutor Destino | Dubladores + Atores", "6ujsvl3VcqM", "Bifrost de Asgard | 10 horas de som ambiente | Thor");
        seed("UCKHhA5hN2UohhFDfNXB_cvQ", "Manual do Mundo", "Ciência", "i74nh87d9TI", "COMO são FABRICADOS os PAINÉIS SOLARES? #Boravê", "hsWe47qkJ1o", "COMO FUNCIONA uma PISTA DE BOLICHE?", "lWJ6NPwyBkk", "O QUE TEM DENTRO de um GLOBO DE NEVE?");
        seed("UCb2vlvWWwJP9YquvIV3NhpQ", "Mundo Conectado", "Tecnologia", "wf6Q_iBY40Q", "DJI Osmo Pocket 4P ou Insta360 Luna Ultra: QUAL É A MELHOR câmera de bolso para produzir vídeos?", "Pm2a8ktOkhg", "90 DIAS trabalhando com o ASUS Zenbook S14", "O7x70mQMqEw", "JBL Cove: música nos quartos e CINEMA EM CASA!");
    }
    static String encode(Collection<Clip> items){
        StringBuilder s=new StringBuilder();
        for(Clip v:items)s.append(v.id).append('\t').append(v.title).append('\t').append(v.channel)
            .append('\t').append(v.duration).append('\t').append(v.cid).append('\n');
        return s.toString();
    }
    static List<Clip> decode(String text){
        List<Clip> out=new ArrayList<>();
        for(String row:text.split("\n")){
            String[] p=row.split("\t",-1);
            if(p.length==5&&VIDEO.matcher(p[0]).matches()&&!p[1].isEmpty()&&(p[4].isEmpty()||CHANNEL.matcher(p[4]).matches()))
                out.add(new Clip(p[0],p[1],p[2],p[3],p[4]));
        }
        return out;
    }
    static Set<String> channels(String input){
        Set<String> ids=new LinkedHashSet<>();
        Matcher m=Pattern.compile("(?<![A-Za-z0-9_-])UC[A-Za-z0-9_-]{22}(?![A-Za-z0-9_-])").matcher(input);
        while(m.find()&&ids.size()<200)ids.add(m.group());
        return ids;
    }
    static String bounded(InputStream stream,int limit)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
        while((n=stream.read(buf))!=-1){
            if(out.size()+n>limit)throw new IOException("size");
            out.write(buf,0,n);
        }
        return out.toString("UTF-8");
    }
    static List<Clip> fetch(String cid)throws Exception{
        if(!CHANNEL.matcher(cid).matches())throw new IOException("id");
        HttpURLConnection c=(HttpURLConnection)new URL("https://www.youtube.com/feeds/videos.xml?channel_id="+cid).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(3000);c.setReadTimeout(4000);
        try{
            if(c.getResponseCode()!=200)throw new IOException("feed");
            try(InputStream in=c.getInputStream()){return parse(bounded(in,524288),cid);}
        }finally{c.disconnect();}
    }
    static List<Clip> parse(String xml,String expected)throws Exception{
        if(xml.contains("<!DOCTYPE")||xml.contains("<!ENTITY")||xml.indexOf(0)>=0)throw new IOException("invalid feed");
        List<Clip> out=new ArrayList<>();
        SAXParserFactory f=SAXParserFactory.newInstance();f.setNamespaceAware(true);
        f.newSAXParser().parse(new InputSource(new StringReader(xml)),new DefaultHandler(){
            int depth,entry,author;
            String id="",title="",channel="",cid="";
            StringBuilder text=new StringBuilder();
            @Override public InputSource resolveEntity(String a,String b)throws SAXException{throw new SAXException("entity");}
            @Override public void startElement(String ns,String name,String q,Attributes attrs)throws SAXException{
                if(++depth>32)throw new SAXException("depth");
                text.setLength(0);
                if(depth==2&&name.equals("entry")){entry=depth;id=title=channel=cid="";}
                if(entry>0&&depth==entry+1&&name.equals("author"))author=depth;
            }
            @Override public void characters(char[] c,int off,int len){if(text.length()<512)text.append(c,off,Math.min(len,512-text.length()));}
            @Override public void endElement(String ns,String name,String q){
                if(entry>0){
                    if(depth==entry+1){
                        if(name.equals("videoId"))id=text.toString().trim();
                        if(name.equals("channelId"))cid=text.toString().trim();
                        if(name.equals("title"))title=text.toString().trim();
                    }
                    if(author>0&&depth==author+1&&name.equals("name"))channel=text.toString().trim();
                    if(depth==author)author=0;
                    if(depth==entry){
                        if(expected.equals(cid)&&VIDEO.matcher(id).matches()&&!title.isEmpty()&&out.size()<8)
                            out.add(new Clip(id,title,channel,"",cid));
                        entry=0;
                    }
                }
                depth--;
            }
        });
        return out;
    }
    static List<Clip> remember(List<Clip> previous,Clip item){
        List<Clip> out=new ArrayList<>();out.add(item);
        for(Clip v:previous)if(!item.id.equals(v.id)&&out.size()<60)out.add(v);
        return out;
    }
    static final Pattern WORD=Pattern.compile("[a-z0-9]{4,}");
    static final Set<String> STOP=new HashSet<>(Arrays.asList("como","isso","voce","para","mais","muito","sobre","essa","esse","quando","shorts","brasil","video","oficial","todos","tudo","porque","pela","pelo","esta","novo"));
    static Set<String> words(String title){
        Set<String> out=new HashSet<>();
        Matcher m=WORD.matcher(java.text.Normalizer.normalize(title.toLowerCase(Locale.ROOT),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}+",""));
        while(m.find())if(!STOP.contains(m.group()))out.add(m.group());
        return out;
    }
    static void plus(Map<String,Integer> counts,String key,int n){
        if(!key.isEmpty())counts.put(key,value(counts,key)+n);
    }
    static int value(Map<String,Integer> counts,String key){Integer v=counts.get(key);return v==null?0:v;}
    static List<Clip> rank(List<Clip> tv,List<Clip> subscriptions,List<Clip> feeds,List<Clip> history,
                           Set<String> followed,Set<String> interests){
        Map<String,Integer> affinity=new HashMap<>(),terms=new HashMap<>(),themes=new HashMap<>();
        Set<String> opened=new HashSet<>();
        for(Clip v:history){
            int weight=opened.size()<10?3:1;opened.add(v.id);
            plus(affinity,v.group(),weight*5);plus(themes,v.topic(),weight*2);
            for(String word:words(v.title))plus(terms,word,weight);
        }
        LinkedHashMap<String,Clip> all=new LinkedHashMap<>();
        Map<String,Integer> scores=new HashMap<>();
        int tier=0;
        for(List<Clip> source:Arrays.asList(tv,subscriptions,feeds,initial)){
            Map<String,Integer> position=new HashMap<>();
            for(Clip v:source){
                if(!VIDEO.matcher(v.id).matches()||v.title.isEmpty())continue;
                if(all.containsKey(v.id)){
                    if(all.get(v.id).cid.isEmpty()&&!v.cid.isEmpty())all.put(v.id,v);
                    continue;
                }
                int base=tier==0?25:tier==1?24:tier==2?12:0;
                int score=base-Math.min(14,2*value(position,v.group()));
                plus(position,v.group(),1);
                all.put(v.id,v);scores.put(v.id,score);
            }
            tier++;
        }
        for(Clip v:all.values()){
            int score=(opened.contains(v.id)?-500:0)+(followed.contains(v.cid)?18:0)+(interests.contains(v.topic())?18:0);
            int shared=0;for(String word:words(v.title))shared+=value(terms,word);
            plus(scores,v.id,score+Math.min(26,value(affinity,v.group()))+Math.min(12,value(themes,v.topic()))+Math.min(12,shared*2));
        }
        List<Clip> out=new ArrayList<>();
        Map<String,Integer> repeats=new HashMap<>();
        while(!all.isEmpty()&&out.size()<24){
            int best=Integer.MIN_VALUE;Clip pick=null;
            for(Clip v:all.values()){
                int score=scores.get(v.id)-18*value(repeats,v.group());
                if(!out.isEmpty()&&out.get(out.size()-1).group().equals(v.group()))score-=35;
                if(score>best){best=score;pick=v;}
            }
            out.add(pick);all.remove(pick.id);plus(repeats,pick.group(),1);
        }
        return out;
    }
    static final List<Clip> starter=rank(Collections.emptyList(),Collections.emptyList(),Collections.emptyList(),
        Collections.emptyList(),Collections.emptySet(),Collections.emptySet());
}
