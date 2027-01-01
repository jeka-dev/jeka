R=$PWD; export PATH=$R/core/jeka-output/distrib/bin:$PATH; F=0; mkdir -p /tmp/w ~/.jeka; export JEKA_USER_HOME=$HOME/.jeka
(bash bootstrap.sh project: pack --clean && jeka project: pack maven: publishLocal -Djeka.test.skip=true) > /tmp/boot.log 2>&1 || { tail -40 /tmp/boot.log; exit 1; }
echo "jeka.distrib.location=$R/core/jeka-output/distrib/bin" >> ~/.jeka/global.properties
cd /tmp/w; G=https://github.com/jeka-dev
c(){ git clone -q ${3:+-b $3} $G/$1 ${2:-$1}; }
t(){ local l="$1" d="$2" e="$3"; shift 3; (cd $d && timeout 1500 bash -c "$*") > /tmp/l.log 2>&1; local r=$? s=PASS; { [ $r = 0 ] && { [ "$e" = - ] || grep -qE "$e" /tmp/l.log; }; } || { s=FAIL; F=1; }
 echo "RESULT $s [$r] $l | $(grep -oE 'Test Found: [0-9]+, Run: [0-9]+, Fail: [0-9]+' /tmp/l.log | tail -1)"; grep -oE "WARN.*(does not match|not compiled).*" /tmp/l.log | sort -u | head -4 | sed 's/^/NOTE /'; [ $s = PASS ] || { echo "::group::$l"; tail -60 /tmp/l.log | cut -c1-300; echo "::endgroup::"; }; }
web(){ local l="$1" d="$2" p="$3"; shift 3; (cd $d && exec setsid bash -c "$*") > /tmp/web.log 2>&1 & local pid=$! c=000; for i in $(seq 1 400); do c=$(curl -s -o /tmp/body -w '%{http_code}' http://localhost:8080$p); [ "$c" != 000 ] && break; kill -0 $pid 2>/dev/null || break; sleep 2; done
 if [ "$c" != 000 ] && [ "$c" -lt 500 ]; then echo "RESULT PASS [http $c] $l | $(head -c 80 /tmp/body | tr '\n' ' ')"; else F=1; echo "RESULT FAIL [http $c] $l"; tail -40 /tmp/web.log | cut -c1-300; fi; kill -TERM -- -$pid 2>/dev/null; docker ps -q | xargs -r docker stop > /dev/null 2>&1; sleep 3; }
new(){ sed -i 's/@kotlin\.preset\./@kotlin.presets./; s/@kotlin\.plugin\./@kotlin.plugins./; s/@kotlin\.pluginOption\./@kotlin.pluginOptions./' $1/jeka.properties; }
case $1 in
again)
 git clone -q https://github.com/djeang/Calculator-jeka Calculator-jeka; git clone -q https://github.com/djeang/devtools devtools
 sudo apt-get install -y -qq fakeroot xvfb > /dev/null 2>&1
 t "calculator test+bundle" Calculator-jeka - 'xvfb-run ./jeka project: test pack && ./jeka bundle: pack'
 t "devtools" devtools - 'jeka project: test pack'
 c demo-zero-conf; c demo-springboot-simple
 t "springboot-simple native" demo-springboot-simple - 'jeka native: compile'; ls -l demo-springboot-simple/jeka-output
 web "springboot-simple native run" demo-springboot-simple / 'F=$(ls -d jeka-output/* | grep -v "\.jar$" | while read f; do [ -f $f ] && [ -x $f ] && echo $f; done | head -1); echo "file $F"; $F'; tail -5 /tmp/web.log
 O="-Djeka.distrib.location= -Djeka.version=0.12.4"
 t "zero-conf native, 0.12.4" demo-zero-conf - "jeka --version $O; jeka docker: buildNative nativeImageName=zo $O && docker run --rm zo Hi"; head -5 /tmp/l.log
 t "zero-conf native, candidate" demo-zero-conf - "jeka docker: buildNative nativeImage.name=zn --clean && docker run --rm zn Hi";;
docker)
 c demo-zero-conf; c demo-springboot-simple; c demo-base-application; c demo-project-springboot-headless
 t "zero-conf docker build+run" demo-zero-conf "Hello Docker" 'jeka docker: build jvmImage.name=z && docker run --rm z "Hello Docker"'
 t "zero-conf docker native build+run" demo-zero-conf "Hello Native" 'jeka docker: buildNative nativeImage.name=zn && docker run --rm zn "Hello Native"'
 t "springboot-simple docker" demo-springboot-simple - 'jeka docker: build jvmImage.name=s'
 web "springboot-simple docker run" demo-springboot-simple / 'docker run --rm -p 8080:8080 s'
 t "base-application test pack" demo-base-application "Test Found" 'jeka test pack'
 t "base-application -p" demo-base-application - 'jeka -p temurin'
 t "base-application runJar" demo-base-application - 'jeka runJar programArgs=temurin'
 t "headless e2e docker" demo-project-springboot-headless - 'jeka project: test pack e2eTest';;
node)
 c working-examples; c demo-project-springboot-angular
 K=working-examples/springboot-kotlin-reactjs
 t "kotlin-reactjs pack, former names" $K - 'jeka pack'
 web "kotlin-reactjs runJar, former names" $K / 'jeka runJar'
 new $K; t "kotlin-reactjs pack, new names" $K - 'jeka pack --clean'
 web "kotlin-reactjs runJar, new names" $K / 'jeka runJar'
 t "angular test pack" demo-project-springboot-angular "Test Found" 'jeka test pack'
 web "angular -p" demo-project-springboot-angular / 'jeka -p'
 t "springboot-multi cleanPack" working-examples/springboot-multi-modules - 'jeka cleanPack';;
wrap)
 t "gradle demo -r" . "##|█" 'jeka -r https://github.com/jeka-dev/demo-gradle-jeka -p https://jeka.dev'
 t "gradle demo native" . "##|█" 'jeka app: install repo=https://github.com/jeka-dev/demo-gradle-jeka name=qr runtime=NATIVE < /dev/null && $(find ~/.jeka $R -name qr -type f | head -1) https://jeka.dev'
 t "maven-multimodule install" . "Hello Hello" 'jeka app: install repo=https://github.com/jeka-dev/demo-maven-multimodule name=mm < /dev/null && $(find ~/.jeka '$R' -name mm -type f | head -1)'
 t "maven-multimodule install native" . "Hello Hello" 'jeka app: uninstall name=mm; jeka app: install repo=https://github.com/jeka-dev/demo-maven-multimodule name=mn runtime=NATIVE < /dev/null && $(find ~/.jeka '$R' -name mn -type f | head -1)'
 t "cowsay install" . "Installed" 'jeka app: install repo=https://github.com/jeka-dev/demo-cowsay name=cowsay < /dev/null && $(find ~/.jeka '$R' -name cowsay -type f | head -1) Installed'
 c demo-maven-jeka-quarkus; web "maven-quarkus -p" demo-maven-jeka-quarkus / './jeka -p';;
desktop)
 sudo apt-get install -y -qq fakeroot xvfb > /dev/null 2>&1
 c Calculator-jeka; c javafx-plugin; c devtools
 t "calculator test+bundle" Calculator-jeka - 'xvfb-run ./jeka project: test pack && ./jeka bundle: pack'
 t "javafx-plugin" javafx-plugin "Test Found" './jeka jekasrc: test pack'
 t "javafx sample" javafx-plugin/samples/sample-1 - 'jeka project: pack'
 t "devtools" devtools - 'jeka project: test pack'
 cat > /tmp/Released.sh <<'X'
X
 mkdir -p rel/src/main/java/a; echo 'package a; public class A { public int f(){ return 1; } }' > rel/src/main/java/a/A.java
 for p in checkstyle:check pmd:check spotbugs:run; do k=${p%:*}; V=$(curl -s https://repo.maven.apache.org/maven2/dev/jeka/$k-plugin/maven-metadata.xml | sed -n 's:.*<release>\(.*\)</release>.*:\1:p'); printf "jeka.java.version=21\njeka.classpath=dev.jeka:$k-plugin:$V\n@project.moduleId=a:b\n@$k=on\n" > rel/jeka.properties; t "released $k-plugin $V" rel - "jeka project: build -D@checkstyle.failOnViolation=false --clean && jeka $k: --doc"; done;;
android)
 git clone -q $G/android-plugin && cd android-plugin; S="-D@android.sdkHome=$ANDROID_HOME"
 t "android plugin tests" . "Test Found" './jeka jekasrc: test pack'
 t library samples/library - "jeka $S project: test pack"; t app samples/app - "jeka $S project: test pack android: bundle lint"; t "app release" samples/app - "jeka $S -D@android.buildType=RELEASE project: pack android: bundle"
 t flavors samples/flavors - "jeka $S android: buildVariants"; t modules samples/modules - "jeka $S project: pack"; t dynamic samples/dynamic - "jeka $S project: pack android: bundle"; t room samples/room - "jeka $S project: pack"
 NDK=$(ls $ANDROID_HOME/ndk | sort -V | tail -1); CM=$(ls $ANDROID_HOME/cmake | sort -V | tail -1); t native samples/native - "jeka $S -D@android.nativeCode.ndkVersion=$NDK -D@android.nativeCode.cmakeVersion=$CM project: pack"
 t "compose, former names" samples/compose - "jeka $S project: pack"; new samples/compose; t "compose, new names" samples/compose - "jeka $S project: pack --clean"; t "compose release, new names" samples/compose - "jeka $S -D@android.buildType=RELEASE -D@android.release.minify=true project: pack";;
native)
 c demo-cowsay; c demo-zero-conf; c demo-springboot-simple
 t "zero-conf native" demo-zero-conf - 'jeka native: compile'
 t "cowsay native" demo-cowsay - './jeka native: compile'
 t "springboot-simple native" demo-springboot-simple - 'jeka native: compile'
 web "springboot-simple native run" demo-springboot-simple / '$(find jeka-output -maxdepth 1 -type f -perm -u+x ! -name "*.jar" | head -1)';;
esac
exit $F
