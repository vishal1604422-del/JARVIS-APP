package com.vishu.jarvis2

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class AuthActivity : Activity() {
    private val api = "https://jarvis-auth-api.vishal1604422.workers.dev"
    private val bg = Color.BLACK
    private val cyan = 0xFF5EE7FF.toInt()
    private val muted = 0xFF8B93A7.toInt()
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private var mode = "login"
    private var pendingEmail = ""
    private var pendingName = ""
    private var pendingPassword = ""

    private fun dp(v:Int) = (v * resources.displayMetrics.density).toInt()
    private fun label(s:String,size:Float,color:Int=Color.WHITE)=TextView(this).apply {
        text=s;textSize=size;setTextColor(color)
    }
    private fun field(h:String,type:Int=InputType.TYPE_CLASS_TEXT)=EditText(this).apply {
        hint=h;setTextColor(Color.WHITE);setHintTextColor(muted);textSize=15f;inputType=type
        background=GradientDrawable().apply{setColor(0xFF101522.toInt());cornerRadius=dp(14).toFloat();setStroke(dp(1),0x665EE7FF)}
        setPadding(dp(16),dp(13),dp(16),dp(13))
        layoutParams=LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(9)}
    }
    private fun button(s:String,action:()->Unit)=TextView(this).apply{
        text=s;textSize=15f;gravity=Gravity.CENTER;setTextColor(if(s=="Create account"||s=="Log in"||s=="Verify email"||s=="Reset password") Color.BLACK else cyan)
        background=GradientDrawable().apply{setColor(if(s=="Create account"||s=="Log in"||s=="Verify email"||s=="Reset password") cyan else 0xFF101522.toInt());cornerRadius=dp(30).toFloat()}
        setPadding(dp(18),dp(14),dp(18),dp(14));layoutParams=LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(12)}
        setOnClickListener{action()}
    }
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);window.statusBarColor=bg;window.navigationBarColor=bg;show("login")}
    private fun show(which:String){
        mode=which
        root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(26),dp(34),dp(26),dp(30));setBackgroundColor(bg)}
        root.addView(label("J A R V I S",15f,cyan))
        root.addView(label(when(which){"signup"->"Create your account";"verify"->"Verify your email";"forgot"->"Reset password";"reset"->"Choose a new password";else->"Welcome back"},29f).apply{typeface=Typeface.create("sans-serif-light",0);setPadding(0,dp(24),0,dp(6))})
        root.addView(label(when(which){"signup"->"Your JARVIS account, synced securely";"verify"->"Enter the 6-digit code sent to your email";"forgot"->"We’ll send a one-time code to your email";"reset"->"Enter the code and your new password";else->"Log in to continue to your assistant"},13f,muted))
        val email=field("Email address",InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val name=field("Your name")
        val pass=field("Password",InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val code=field("6-digit OTP",InputType.TYPE_CLASS_NUMBER)
        when(which){
            "signup"->{root.addView(name);root.addView(email);root.addView(pass);root.addView(button("Create account"){val n=name.text.toString().trim();val e=email.text.toString().trim();val p=pass.text.toString();if(n.length<2||e.isBlank()||p.length<10){say("Name, valid email and password of at least 10 characters required.");return@button};pendingEmail=e;pendingName=n;pendingPassword=p;request("/auth/signup",JSONObject().put("name",n).put("email",e).put("password",p)){if(it.optBoolean("success")){request("/auth/send-otp",JSONObject().put("email",e).put("purpose","verify")){if(it.optBoolean("success"))show("verify")else say(it.optString("error","Could not send code"))}}else say(it.optString("error","Signup failed"))}})}
            "verify"->{root.addView(email.apply{setText(pendingEmail);isEnabled=false});root.addView(code);root.addView(button("Verify email"){request("/auth/verify-otp",JSONObject().put("email",pendingEmail).put("purpose","verify").put("code",code.text.toString())){if(it.optBoolean("success")){if(it.has("token"))saveAndOpen(it) else show("login")}else say(it.optString("error","Verification failed"))}});root.addView(button("Resend code"){request("/auth/send-otp",JSONObject().put("email",pendingEmail).put("purpose","verify")){say(it.optString("message",it.optString("error","Request complete")))}})}
            "forgot"->{root.addView(email);root.addView(button("Send reset code"){pendingEmail=email.text.toString().trim();request("/auth/send-otp",JSONObject().put("email",pendingEmail).put("purpose","reset")){if(it.optBoolean("success"))show("reset")else say(it.optString("error","Could not send code"))}})}
            "reset"->{root.addView(email.apply{setText(pendingEmail);isEnabled=false});root.addView(code);root.addView(pass.apply{hint="New password"});root.addView(button("Reset password"){request("/auth/reset-password",JSONObject().put("email",pendingEmail).put("code",code.text.toString()).put("password",pass.text.toString())){if(it.optBoolean("success")){say("Password reset. Please log in.");show("login")}else say(it.optString("error","Reset failed"))}})}
            else->{root.addView(email);root.addView(pass);root.addView(button("Log in"){request("/auth/login",JSONObject().put("email",email.text.toString().trim()).put("password",pass.text.toString())){if(it.optBoolean("success"))saveAndOpen(it)else say(it.optString("error","Login failed"))}});root.addView(button("Create account"){show("signup")});root.addView(button("Forgot password?"){show("forgot")})}
        }
        status=label("",13f,muted).apply{setPadding(0,dp(14),0,0)};root.addView(status)
        setContentView(ScrollView(this).apply{isFillViewport=true;addView(root)})
    }
    private fun say(s:String){runOnUiThread{status.text=s}}
    private fun request(path:String,body:JSONObject,done:(JSONObject)->Unit){
        status.text="Please wait…"
        Thread{val result=try{val c=URL(api+path).openConnection() as HttpURLConnection;c.requestMethod="POST";c.connectTimeout=12000;c.readTimeout=18000;c.doOutput=true;c.setRequestProperty("Content-Type","application/json");c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))};val stream=if(c.responseCode in 200..299)c.inputStream else c.errorStream;val raw=stream?.bufferedReader()?.use{it.readText()}?: "{}";c.disconnect();JSONObject(raw)}catch(e:Exception){JSONObject().put("success",false).put("error","Network error. Please try again.")};runOnUiThread{done(result)}}.start()
    }
    private fun saveAndOpen(o:JSONObject){getSharedPreferences("jarvis_auth",MODE_PRIVATE).edit().putString("token",o.optString("token")).putString("email",o.optJSONObject("user")?.optString("email","")?:"").putString("name",o.optJSONObject("user")?.optString("name","")?:"").apply();startActivity(android.content.Intent(this,MainActivity::class.java));finish()}
}