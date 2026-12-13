package org.amqp.notification;

import java.util.ArrayList;
import java.util.List;

import org.apache.cordova.CallbackContext;
import org.apache.cordova.CordovaPlugin;
import org.apache.cordova.CordovaWebView;
import org.apache.cordova.CordovaInterface;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.*;

import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;
import android.util.Log;

import org.amqp.notification.PushNotification;
import android.util.Pair;
import com.rabbitmq.client.Channel;

public class Push extends CordovaPlugin {
	public static CallbackContext clbContext;
	public static boolean inPause;
	public static String notificationEventListener;
	public static CordovaInterface cordovaImpl;
	public static CordovaWebView cordovaWebView;

	public static final String TAG = "Push";
	private NotificationService notificationService;

	public Push() {
		Log.e("RabbitMQ - Push Debug", "Push instance created");
	}

	public static final String ACTION_INITIALIZE = "connect";

	@Override
    public void pluginInitialize()
    {
		this.notificationService = new NotificationService();
		this.cordovaWebView = this.webView;
		this.cordovaImpl = cordova;

    }

	@Override
	public boolean execute(String action, JSONArray args, CallbackContext callbackContext) {
			Log.e("RabbitMQ - Push Debug", "Action received: " + action);

			if ("listenQueue".equals(action)) {
				Log.e("RabbitMQ - Push Debug", "Processing action: createDirectQueueWithBinding");
				this.cordova.getThreadPool().execute(() -> {
					try {
						notificationService.listenQueue(args.getString(0));
						callbackContext.success();
					} catch (JSONException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (IOException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (Exception e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					}
				});

				return true;
			}

			if ("sendMessage".equals(action)) {
				this.cordova.getThreadPool().execute(() -> {
					try {
						notificationService.sendMessage(args.getString(0), args.getString(1), args.getString(2));
						callbackContext.success();
					} catch (JSONException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (IOException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (Exception e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					}
				});
				return true;
			}

			if ("sendAck".equals(action)) {
				this.cordova.getThreadPool().execute(() -> {
					try {
						notificationService.sendAck(args.getLong(0), args.getString(1));
						callbackContext.success();
					} catch (JSONException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (IOException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (Exception e) {
							e.printStackTrace();
							callbackContext.error(e.getMessage());
					}
				});
				return true;
			}

			if ("sendReject".equals(action)) {
				this.cordova.getThreadPool().execute(() -> {
					try {
						notificationService.sendReject(args.getLong(0), args.getString(1));
						callbackContext.success();
					} catch (JSONException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (IOException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (Exception e) {
							e.printStackTrace();
							callbackContext.error(e.getMessage());
					}
				});
				return true;
			}

			if ("closeConnection".equals(action)) {
				this.cordova.getThreadPool().execute(() -> {
					try {
						notificationService.closeConnection();
						callbackContext.success();
					} catch (IOException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (Exception e) {
							e.printStackTrace();
							callbackContext.error(e.getMessage());
					}
				});

				return true;
			}
			
			if (ACTION_INITIALIZE.equals(action)) {
				this.cordova.getThreadPool().execute(() -> {
					try {
						if (args.length() > 0 && args.getJSONObject(0).has("notificationListener")) {
							notificationEventListener = args.getJSONObject(0).getString("notificationListener");
							Log.e("RabbitMQ - Push Debug", "Notification listener set: " + notificationEventListener);
						} else {
							Log.e("RabbitMQ - Push Debug", "Notification listener not provided in arguments.");
						}

						Log.e("RabbitMQ - Push INIT", "Initialization complete");

						notificationService.connect(args.getJSONObject(0).getJSONObject("configuration"));
						callbackContext.success();
					} catch (JSONException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (IOException e) {
						e.printStackTrace();
						callbackContext.error(e.getMessage());
					} catch (Exception e) {
							e.printStackTrace();
							callbackContext.error(e.getMessage());
					}
				});
				return true;
			}

			// unknown action
			callbackContext.error("RabbitMQ - Push - Invalid action: " + action);
			return false;


	}

	public static boolean isActive() {

		if (cordovaWebView != null) {
			return true;
		}
		return false;
	}


	@Override
	public void onPause(boolean multitasking) {
		super.onPause(multitasking);
		Push.inPause = true;
	}

	@Override
	public void onResume(boolean multitasking) {
		super.onResume(multitasking);
		Push.inPause = false;
	}

	public static void proceedNotification(PushNotification extras) {
		if (null != extras) {
			if (null != cordovaWebView) {
				try {
					String message = extras.content; // message String
					String arg;
					try {
						// Re-serialized: strict JSON, and nothing after the object survives.
						arg = new JSONObject(message).toString();
					} catch (JSONException ex) {
						// Not a JSON object: pass it as a JS string literal, everything escaped.
						arg = JSONObject.quote(message);
					}
					// Allowed in JSON strings, but line breaks to JS engines older than ES2019.
					arg = arg.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029");

					cordovaWebView.sendJavascript("window.push.listenerCallback(" + extras.deliveryTag + ", " + arg + ")");
				} catch (Exception e) {
					Log.e("RabbitMQ -JScript Push", "Error while sending notification", e);
				}
			}
		}
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		cordovaWebView = null;
	}

	@Override
	public boolean onOverrideUrlLoading(String url) {
		return false;
	}

}
