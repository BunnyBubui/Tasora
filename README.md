<div align="center">

<h1>Tasora</h1>

<p>แอปจัดการงานบน Android ที่เก็บทุกอย่างไว้ในเครื่องคุณ<br>
ไม่ต้องสมัครสมาชิก ไม่ส่งข้อมูลงานไปที่ไหน</p>

<p>
<a href="https://github.com/BunnyBubui/Tasora/releases/latest"><img alt="รุ่นล่าสุด" src="https://img.shields.io/github/v/release/BunnyBubui/Tasora?label=%E0%B8%A3%E0%B8%B8%E0%B9%88%E0%B8%99&color=1F56D6"></a>
<img alt="Android 8.0 ขึ้นไป" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84">
<img alt="Kotlin และ Java" src="https://img.shields.io/badge/Kotlin%20%2B%20Java-7F52FF">
</p>

<p>
<a href="https://github.com/BunnyBubui/Tasora/releases/latest"><b>ดาวน์โหลดรุ่นล่าสุด</b></a>
</p>

</div>

<hr>

<p>หน้าตาทำตามแบบ ColorOS และขยับนุ่มแบบเดียวกับแอปกล้อง Lumora ข้อมูลทั้งหมดอยู่ในฐานข้อมูล SQLite ของเครื่อง ส่งออกและนำเข้าเป็นไฟล์ JSON ได้</p>

<h2>สิ่งที่ทำได้</h2>

<table>
<tr>
<td width="50%" valign="top">
<h3>งาน</h3>
<p>งานย่อยซ้อนได้หลายชั้น ความสำคัญ P0 ถึง P4 หมวดหมู่ที่ตั้งเอง ค้นหา และตัวกรอง มีนัดหมายที่บอกว่าอีกกี่วันถึง เดตไลน์ที่เตือนล่วงหน้าได้ ทำซ้ำรายวัน รายสัปดาห์ รายปี และผูกลำดับให้งานที่ต้องรออีกงานเสร็จก่อน</p>
</td>
<td width="50%" valign="top">
<h3>เวลา</h3>
<p>มุมมองรายวันและรายสัปดาห์ โหมด Focus จับเวลาและปักหมุดหน้าจอ พร้อมประวัติการใช้ ช่วงเวลาที่กันไว้ไม่ให้งานเข้ามารบกวน เป้าหมายใหญ่บนหน้าหลัก วิดเจ็ต และปุ่มลัดใน Quick Settings</p>
</td>
</tr>
<tr>
<td width="50%" valign="top">
<h3>กำลังใจ</h3>
<p>ทำงานเสร็จแล้วได้ดาวหยอดลงโหล เอียงหรือเขย่าเครื่องแล้วดาวขยับตาม เก็บไปแลกรางวัลที่ตั้งเอง ปิดระบบนี้ได้โดยข้อมูลไม่หาย และจดได้ว่าได้อะไรจากงานที่เสร็จ แล้วเปิดย้อนดูทีหลัง</p>
</td>
<td width="50%" valign="top">
<h3>ข้อมูลของคุณ</h3>
<p>ส่งออกและนำเข้า JSON เก็บสำรองได้ แอปมีสิทธิ์อินเทอร์เน็ตเฉพาะตอนตรวจและดาวน์โหลดอัปเดตจาก GitHub ไม่ส่งข้อมูลงานออกจากเครื่อง</p>
</td>
</tr>
</table>

<h2>อัปเดตแอป</h2>

<p>เปิดเมนูเครื่องมือ แล้วเลือก <kbd>อัปเดตแอป</kbd> แอปจะดูรุ่นใหม่จากหน้า Releases ดาวน์โหลด ตรวจขนาด SHA-256 และชื่อแพ็กเกจของไฟล์ แล้วเปิดตัวติดตั้งของระบบ ตรวจอัตโนมัติตอนเปิดแอปวันละไม่เกินสองครั้ง ปิดได้ในหน้าเดียวกัน</p>

<blockquote>
<b>ก่อนติดตั้งครั้งแรก</b><br>
ถ้าเคยติดตั้งรุ่นทดสอบที่เซ็นด้วยกุญแจอื่น ระบบจะแจ้งว่าลายเซ็นไม่ตรง ให้ส่งออก JSON ไว้ก่อน ถอนแอปเดิม ติดตั้งรุ่นใหม่ แล้วนำเข้า JSON กลับมา หลังจากนั้นทุกรุ่นติดตั้งทับกันได้โดยข้อมูลไม่หาย
</blockquote>

<h2>สำหรับผู้พัฒนา</h2>

<details>
<summary><b>ปล่อยรุ่นใหม่</b></summary>
<br>
<ol>
<li>เพิ่ม versionCode และ versionName ใน <code>app/build.gradle.kts</code></li>
<li>เขียนบันทึกรุ่นไว้ที่ <code>docs/releases/v(เลขรุ่น).txt</code></li>
<li>ใน GitHub ไปที่ Actions เลือก Tasora Android แล้วกด Run workflow พร้อมติ๊ก release หรือจะ push แท็ก <code>v(เลขรุ่น)</code> ก็ได้</li>
</ol>
<p>workflow จะทดสอบ บิลด์ เซ็น และสร้าง Release พร้อมไฟล์ APK กับไฟล์ SHA-256 ถ้ารุ่นนั้นมี Release อยู่แล้วจะหยุด ไม่เขียนทับ</p>
<p>กุญแจเซ็นไม่อยู่ในโปรเจกต์ ต้องตั้ง Secrets สี่ตัวใน Settings, Secrets and variables, Actions คือ <code>TASORA_KEYSTORE_B64</code> (ไฟล์ keystore แปลงเป็น base64) <code>TASORA_STORE_PASS</code> <code>TASORA_KEY_ALIAS</code> และ <code>TASORA_KEY_PASS</code> ต้องใช้กุญแจเดิมทุกรุ่น ถ้าเปลี่ยนกุญแจ เครื่องที่ติดตั้งไว้จะอัปเดตทับไม่ได้</p>
</details>

<details>
<summary><b>บิลด์เอง</b></summary>
<br>
<p>ต้องมี JDK 17 กับ Android SDK 35 และ Gradle 8.9</p>
<pre>gradle :app:testDebugUnitTest :app:assembleDebug :app:lintDebug</pre>
<p>รุ่น release ใช้ <code>:app:assembleRelease</code> พร้อมตั้งตัวแปร <code>TASORA_KEYSTORE</code> <code>TASORA_STORE_PASS</code> <code>TASORA_KEY_ALIAS</code> <code>TASORA_KEY_PASS</code></p>
</details>

<details>
<summary><b>ข้อจำกัด</b></summary>
<br>
<ul>
<li>Focus ใช้การปักหมุดหน้าจอที่ผู้ใช้ยกเลิกได้เอง ไม่ใช่โหมดคีออสก์ และไม่ได้ปิดกั้นทุกแอป</li>
<li>การเตือนใช้ alarm แบบไม่ตรงเวลาเป๊ะ ระบบอาจเลื่อนได้เล็กน้อย</li>
<li>ฐานข้อมูลเป็นเวอร์ชัน 6 รุ่นเก่ากว่าอัปเกรดให้เอง แต่ย้อนกลับไปรุ่นเก่าไม่ได้ ควรส่งออก JSON ไว้ก่อนอัปเดตเสมอ</li>
<li>โฟลเดอร์ <code>docs/</code> เป็นรายการทดสอบบนเครื่องจริงของแต่ละรุ่น</li>
</ul>
</details>
